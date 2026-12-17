/*
 * Copyright © 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.gravitee.apim.reporter.elasticsearch;

import io.gravitee.apim.reporter.common.MetricsType;
import io.gravitee.apim.reporter.common.bulk.BulkProcessor;
import io.gravitee.apim.reporter.common.bulk.backpressure.BulkDropper;
import io.gravitee.apim.reporter.common.bulk.compressor.NoneBulkCompressor;
import io.gravitee.apim.reporter.common.formatter.FormatterFactory;
import io.gravitee.apim.reporter.common.formatter.FormatterFactoryConfiguration;
import io.gravitee.apim.reporter.common.formatter.Type;
import io.gravitee.apim.reporter.common.templating.FreeMarkerComponent;
import io.gravitee.apim.reporter.elasticsearch.bulk.ElasticBulkSender;
import io.gravitee.apim.reporter.elasticsearch.bulk.ElasticBulkTransformer;
import io.gravitee.apim.reporter.elasticsearch.config.PipelineConfiguration;
import io.gravitee.apim.reporter.elasticsearch.config.ReporterConfiguration;
import io.gravitee.apim.reporter.elasticsearch.factory.BeanFactory;
import io.gravitee.apim.reporter.elasticsearch.factory.BeanFactoryBuilder;
import io.gravitee.apim.reporter.elasticsearch.mapping.IndexPreparer;
import io.gravitee.common.service.AbstractService;
import io.gravitee.elasticsearch.client.Client;
import io.gravitee.node.api.Node;
import io.gravitee.reporter.api.Reportable;
import io.gravitee.reporter.api.Reporter;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import lombok.CustomLog;
import lombok.RequiredArgsConstructor;

/**
 * @author David BRASSELY (david.brassely at graviteesource.com)
 * @author GraviteeSource Team
 */
@RequiredArgsConstructor
@CustomLog
public class ElasticsearchReporter extends AbstractService<Reporter> implements Reporter {

    private final Node node;
    private final ReporterConfiguration reporterConfiguration;
    private final PipelineConfiguration pipelineConfiguration;
    private final FreeMarkerComponent freeMarkerComponent;
    private final Client client;
    private final DroppedDocumentsMetric droppedDocumentsMetric;

    private final Set<Class<? extends Reportable>> acceptableReportables = new HashSet<>();
    private final AtomicLong droppedDocuments = new AtomicLong();
    private BulkProcessor bulkProcessor;
    private volatile SetupState setupState = SetupState.PREPARING;
    private volatile CompositeDisposable disposables;

    private enum SetupState {
        PREPARING,
        READY,
        FAILED,
    }

    @Override
    protected void doStart() throws Exception {
        if (reporterConfiguration.isEnabled()) {
            super.doStart();
            log.info("Starting Elastic reporter engine...");
            disposables = new CompositeDisposable();
            disposables.add(Flowable.interval(1, 1, TimeUnit.MINUTES).subscribe(tick -> logDroppedDocuments()));

            BeanFactory beanFactory = BeanFactoryBuilder.buildFactory(client, reporterConfiguration);
            if (beanFactory == null) {
                log.info("Starting Elastic reporter engine... ERROR");
                return;
            }

            // Initialize available reportable classes
            for (MetricsType type : MetricsType.values()) {
                acceptableReportables.add(type.getClazz());
            }

            IndexPreparer preparer = beanFactory.createIndexPreparer(
                reporterConfiguration,
                pipelineConfiguration,
                freeMarkerComponent,
                client
            );
            disposables.add(
                preparer
                    .prepare()
                    .subscribe(
                        () -> {
                            setupState = SetupState.READY;
                            log.debug("Index mapping template successfully defined");
                            log.info("Starting Elastic reporter engine... DONE");
                        },
                        throwable -> {
                            setupState = SetupState.FAILED;
                            log.error(
                                "{}. The Elasticsearch reporter is disabled: no analytics will be written to Elasticsearch until the gateway restarts.",
                                throwable.getMessage(),
                                throwable
                            );
                        }
                    )
            );

            FormatterFactoryConfiguration formatterFactoryConfiguration = beanFactory.createFormatterFactoryConfiguration();
            bulkProcessor = new BulkProcessor(
                new ElasticBulkSender(client),
                reporterConfiguration.getBulkConfiguration(),
                new ElasticBulkTransformer(
                    new FormatterFactory(node, formatterFactoryConfiguration).getFormatter(Type.ELASTICSEARCH),
                    pipelineConfiguration,
                    beanFactory.createIndexNameGenerator(reporterConfiguration)
                ),
                new NoneBulkCompressor(),
                new BulkDropper(droppedDocumentsMetric)
            );
            bulkProcessor.start();
        }
    }

    /**
     * Documents are indexed only once the index templates are in place: indexing before, or after they failed, would create
     * indices with a dynamic mapping.
     */
    @Override
    public void report(Reportable reportable) {
        if (reporterConfiguration.isEnabled()) {
            switch (setupState) {
                case READY -> bulkProcessor.process(reportable);
                case PREPARING, FAILED -> {
                    droppedDocuments.incrementAndGet();
                    droppedDocumentsMetric.droppedDuringSetup(reportable);
                }
            }
        }
    }

    private void logDroppedDocuments() {
        final long dropped = droppedDocuments.getAndSet(0);
        if (dropped == 0) {
            return;
        }
        if (setupState == SetupState.FAILED) {
            log.warn(
                "The Elasticsearch reporter is disabled since its setup failed at startup: {} documents dropped in the last minute.",
                dropped
            );
        } else {
            log.warn("{} documents dropped in the last minute while the Elasticsearch reporter was setting up.", dropped);
        }
    }

    @Override
    public boolean canHandle(Reportable reportable) {
        return acceptableReportables.contains(reportable.getClass());
    }

    @Override
    protected void doStop() throws Exception {
        if (reporterConfiguration.isEnabled()) {
            super.doStop();
            if (disposables != null) {
                disposables.dispose();
            }
            if (bulkProcessor != null) {
                bulkProcessor.stop();
            }
            log.info("Stopping Elastic reporter engine... DONE");
        }
    }
}

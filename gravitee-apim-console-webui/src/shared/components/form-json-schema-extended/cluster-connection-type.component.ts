/*
 * Copyright (C) 2015 The Gravitee team (http://gravitee.io)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Component, OnInit } from '@angular/core';
import { FieldType, FieldTypeConfig } from '@ngx-formly/core';
import { combineLatest, Observable, of } from 'rxjs';
import { catchError, map, shareReplay, startWith, switchMap } from 'rxjs/operators';

import { ClusterService } from '../../../services-ngx/cluster.service';
import { DeployedCluster, DeployedClusterConnection } from '../../../entities/management-api-v2';

@Component({
  selector: 'cluster-connection-type',
  templateUrl: './cluster-connection-type.component.html',
  styleUrls: ['./cluster-connection-type.component.scss'],
  standalone: false,
})
export class ClusterConnectionTypeComponent extends FieldType<FieldTypeConfig> implements OnInit {
  filteredConnections$: Observable<DeployedClusterConnection[]>;
  connectionNotFound$: Observable<boolean>;

  constructor(private readonly clusterService: ClusterService) {
    super();
  }

  ngOnInit() {
    const clusterCrossIdControl = this.form.get('clusterCrossId');
    if (!clusterCrossIdControl) {
      this.filteredConnections$ = of([]);
      this.connectionNotFound$ = of(false);
      return;
    }

    const allClusters$ = this.clusterService.listDeployed().pipe(
      catchError(() => of([])),
      shareReplay(1),
    );

    const boundClusterCrossId = clusterCrossIdControl.value;
    const boundConnectionCrossId = this.formControl.value;
    const clusterConnections$ = clusterCrossIdControl.valueChanges.pipe(
      startWith(clusterCrossIdControl.value),
      switchMap(crossId => {
        if (!crossId) return of({ cluster: undefined as DeployedCluster | undefined, connections: [] as DeployedClusterConnection[] });
        return allClusters$.pipe(
          map(clusters => {
            const cluster = clusters.find(c => c.crossId === crossId);
            return { cluster, connections: cluster?.connections ?? [] };
          }),
        );
      }),
      shareReplay(1),
    );
    // On a cluster the user is not a member of, the management API only accepts the connection already in use.
    this.filteredConnections$ = clusterConnections$.pipe(
      map(({ cluster, connections }) =>
        cluster?.bindable === false
          ? connections.filter(c => cluster.crossId === boundClusterCrossId && c.crossId === boundConnectionCrossId)
          : connections,
      ),
      shareReplay(1),
    );

    const currentValue$ = this.formControl.valueChanges.pipe(startWith(this.formControl.value ?? ''));

    this.connectionNotFound$ = combineLatest([currentValue$, clusterConnections$]).pipe(
      map(([term, { connections }]) => {
        if (!term) return false;
        return !connections.some(c => c.crossId === term);
      }),
      shareReplay(1),
    );
  }
}

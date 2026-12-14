<#-- @ftlvariable name="@timestamp" type="java.lang.String" -->
<#-- @ftlvariable name="index" type="java.lang.String" -->
<#-- @ftlvariable name="pipeline" type="java.lang.String" -->
<#-- @ftlvariable name="gateway" type="java.lang.String" -->
<#-- @ftlvariable name="metrics" type="io.gravitee.reporter.api.v4.metric.MessageMetrics" -->
<#-- @ftlvariable name="contentLength" type="java.lang.Long" -->
<#-- @ftlvariable name="count" type="java.lang.Long" -->
<#-- @ftlvariable name="errorCount" type="java.lang.Long" -->
<#-- @ftlvariable name="countIncrement" type="java.lang.Long" -->
<#-- @ftlvariable name="errorCountIncrement" type="java.lang.Long" -->
<#-- @ftlvariable name="gatewayLatencyMs" type="java.lang.Long" -->
<#if index??>
{ "index" : { "_index" : "${index?json_string}", "_id" : "${metrics.getCorrelationId()?json_string}-${metrics.getConnectorType().getLabel()?json_string}"} }
</#if>
<@compress single_line=true>
{
  "gateway":"${gateway?json_string}"
  <#if !index??>
  ,"_id" : "${metrics.getCorrelationId()?json_string}-${metrics.getConnectorType().getLabel()?json_string}"
  ,"type": "v4-message-metrics"
  ,"date" : "${date?json_string}"
  </#if>
  ,"@timestamp":"${@timestamp?json_string}"
  ,"request-id":"${metrics.getRequestId()?json_string}"
  ,"api-id":"${metrics.getApiId()?json_string}"
  ,"api-name":"${metrics.getApiName()?json_string}"
  <#if metrics.getOrganizationId()??>
    ,"org-id":"${metrics.getOrganizationId()?json_string}"
  </#if>
  <#if metrics.getEnvironmentId()??>
    ,"env-id":"${metrics.getEnvironmentId()?json_string}"
  </#if>
  <#if metrics.getClientIdentifier()??>
  ,"client-identifier":"${metrics.getClientIdentifier()?json_string}"
  </#if>
  ,"correlation-id":"${metrics.getCorrelationId()?json_string}"
  <#if metrics.getParentCorrelationId()??>
  ,"parent-correlation-id":"${metrics.getParentCorrelationId()?json_string}"
  </#if>
  ,"operation":"${metrics.getOperation().getLabel()?json_string}"
  ,"connector-type":"${metrics.getConnectorType().getLabel()?json_string}"
  ,"connector-id":"${metrics.getConnectorId()?json_string}"
  <#if (metrics.getPlanId())??>
  ,"plan-id":"${metrics.getPlanId()?json_string}"
  </#if>
  <#if (metrics.getApplicationId())??>
  ,"application-id":"${metrics.getApplicationId()?json_string}"
  </#if>
  <#if (metrics.getEntrypointId())??>
  ,"entrypoint-id":"${metrics.getEntrypointId()?json_string}"
  </#if>
  <#if (metrics.getSchemaVersion())??>
  ,"schema-version":${metrics.getSchemaVersion()?c}
  </#if>
  <#if contentLength??>
    ,"content-length":${contentLength}
  </#if>
  <#if count??>
  ,"count":${count}
  </#if>
  <#if errorCount??>
  ,"error-count":${errorCount}
  </#if>
  <#if countIncrement??>
    ,"count-increment":${countIncrement}
  </#if>
  <#if errorCountIncrement??>
    ,"error-count-increment":${errorCountIncrement}
  </#if>
  <#if metrics.isError()>
  ,"error":"${metrics.isError()?c}"
  </#if>
  <#if gatewayLatencyMs??>
  ,"gateway-latency-ms":${gatewayLatencyMs}
  </#if>
  <#if metrics.getCustomMetrics()??>
  ,"custom": {
  <#list metrics.getCustomMetrics() as propKey, propValue>
    "${propKey?json_string}":"${propValue?json_string}"<#sep>,</#sep>
  </#list>
  }
  </#if>
  <#if (metrics.longAdditionalMetrics())?? || (metrics.doubleAdditionalMetrics())?? || (metrics.keywordAdditionalMetrics())?? || (metrics.boolAdditionalMetrics())?? || (metrics.intAdditionalMetrics())?? || (metrics.stringAdditionalMetrics())?? || (metrics.jsonAdditionalMetrics())?? || (metrics.keywordListAdditionalMetrics())??>
  ,"additional-metrics": {
    <#assign additionalMetrics = []>
    <#if (metrics.longAdditionalMetrics())??>
      <#list metrics.longAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":' + propValue]>
      </#list>
    </#if>
    <#if (metrics.doubleAdditionalMetrics())??>
      <#list metrics.doubleAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":' + propValue]>
      </#list>
    </#if>
    <#if (metrics.keywordAdditionalMetrics())??>
      <#list metrics.keywordAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":"' + propValue?json_string + '"']>
      </#list>
    </#if>
    <#if (metrics.keywordListAdditionalMetrics())??>
      <#list metrics.keywordListAdditionalMetrics() as propKey, propValues>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":[' + propValues?map(v -> '"' + v?json_string + '"')?join(',') + ']']>
      </#list>
    </#if>
    <#if (metrics.boolAdditionalMetrics())??>
      <#list metrics.boolAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":' + propValue?string('true', 'false')]>
      </#list>
    </#if>
    <#if (metrics.intAdditionalMetrics())??>
      <#list metrics.intAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":' + propValue]>
      </#list>
    </#if>
    <#if (metrics.stringAdditionalMetrics())??>
      <#list metrics.stringAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":"' + propValue?json_string + '"']>
      </#list>
    </#if>
    <#if (metrics.jsonAdditionalMetrics())??>
      <#list metrics.jsonAdditionalMetrics() as propKey, propValue>
        <#assign additionalMetrics = additionalMetrics + ['"' + propKey?json_string + '":"' + propValue?json_string + '"']>
      </#list>
    </#if>
      ${additionalMetrics?join(',')}
  }
  </#if>
}</@compress>

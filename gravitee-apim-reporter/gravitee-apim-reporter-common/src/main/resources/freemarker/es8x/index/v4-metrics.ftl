<#-- @ftlvariable name="@timestamp" type="java.lang.String" -->
<#-- @ftlvariable name="index" type="java.lang.String" -->
<#-- @ftlvariable name="pipeline" type="java.lang.String" -->
<#-- @ftlvariable name="gateway" type="java.lang.String" -->
<#-- @ftlvariable name="metrics" type="io.gravitee.reporter.api.v4.metric.Metrics" -->
<#-- @ftlvariable name="endpointResponseTimeMs" type="java.lang.Long" -->
<#-- @ftlvariable name="endpointResponseTtfbMs" type="java.lang.Long" -->
<#-- @ftlvariable name="endpointConnectTimeMs" type="java.lang.Long" -->
<#-- @ftlvariable name="endpointResponseTimeNs" type="java.lang.Long" -->
<#-- @ftlvariable name="endpointResponseTtfbNs" type="java.lang.Long" -->
<#-- @ftlvariable name="endpointConnectTimeNs" type="java.lang.Long" -->
<#-- @ftlvariable name="gatewayResponseTimeMs" type="java.lang.Long" -->
<#-- @ftlvariable name="gatewayLatencyMs" type="java.lang.Long" -->
<#-- @ftlvariable name="gatewayResponseTimeNs" type="java.lang.Long" -->
<#-- @ftlvariable name="gatewayLatencyNs" type="java.lang.Long" -->
<#-- @ftlvariable name="requestContentLength" type="java.lang.Long" -->
<#-- @ftlvariable name="responseContentLength" type="java.lang.Long" -->
<#-- @ftlvariable name="documentId" type="java.lang.String" -->
<#-- @ftlvariable name="connectionPhase" type="java.lang.String" -->
<#if index??>
{ "${bulkOperation?json_string}" : { "_index" : "${index?json_string}", "_id" : "${documentId?json_string}"<#if pipeline??>, "pipeline" : "${pipeline?json_string}"</#if>} }
</#if>
<@compress single_line=true>
{
  "gateway":"${gateway?json_string}"
  <#if !index??>
  ,"_id" : "${documentId?json_string}"
  ,"type": "v4-metrics"
  ,"date" : "${date?json_string}"
  </#if>
  ,"@timestamp":"${@timestamp?json_string}"
  ,"request-id":"${metrics.getRequestId()?json_string}"
  <#if metrics.getTraceId()?has_content>
  ,"trace-id":"${metrics.getTraceId()?json_string}"
  </#if>
  <#if metrics.getSpanId()?has_content>
  ,"span-id":"${metrics.getSpanId()?json_string}"
  </#if>
  <#if metrics.getClientIdentifier()??>
  ,"client-identifier":"${metrics.getClientIdentifier()?json_string}"
  </#if>
  <#if metrics.getTransactionId()??>
  ,"transaction-id":"${metrics.getTransactionId()?json_string}"
  </#if>
  <#if metrics.getDecisionId()?? && metrics.getDecisionId()?has_content>
  ,"decision-id":[<#list metrics.getDecisionId() as decisionId>"${decisionId?json_string}"<#sep>,</#sep></#list>]
  </#if>
  <#if metrics.getApiId()??>
  ,"api-id":"${metrics.getApiId()?json_string}"
  </#if>
  <#if metrics.getApiName()??>
  ,"api-name":"${metrics.getApiName()?json_string}"
  </#if>
  <#if metrics.getApiProductId()??>
  ,"api-product-id":"${metrics.getApiProductId()?json_string}"
  </#if>
  <#if metrics.getOrganizationId()??>
    ,"org-id":"${metrics.getOrganizationId()?json_string}"
  </#if>
  <#if metrics.getEnvironmentId()??>
    ,"env-id":"${metrics.getEnvironmentId()?json_string}"
  </#if>
  <#if metrics.getPlanId()??>
  ,"plan-id":"${metrics.getPlanId()?json_string}"
  </#if>
  <#if metrics.getApplicationId()??>
  ,"application-id":"${metrics.getApplicationId()?json_string}"
  </#if>
  <#if metrics.getApplicationName()??>
  ,"application-name":"${metrics.getApplicationName()?json_string}"
  </#if>
  <#if metrics.getSubscriptionId()??>
  ,"subscription-id":"${metrics.getSubscriptionId()?json_string}"
  </#if>
  <#if metrics.getTenant()??>
  ,"tenant":"${metrics.getTenant()?json_string}"
  </#if>
  <#if metrics.getZone()??>
  ,"zone":"${metrics.getZone()?json_string}"
  </#if>
  <#if metrics.getHttpMethod()??>
  ,"http-method":${metrics.getHttpMethod().code()?c}
  </#if>
  <#if metrics.getLocalAddress()??>
  ,"local-address":"${metrics.getLocalAddress()?json_string}"
  </#if>
  <#if metrics.getRemoteAddress()??>
  ,"remote-address":"${metrics.getRemoteAddress()?json_string}"
  </#if>
  <#if metrics.getHost()??>
  ,"host":"${metrics.getHost()?json_string}"
  </#if>
  <#if metrics.getUri()??>
  ,"uri":"${metrics.getUri()?json_string}"
  </#if>
  <#if metrics.getPathInfo()??>
  ,"path-info":"${metrics.getPathInfo()?json_string}"
  </#if>
  <#if metrics.getMappedPath()??>
  ,"mapped-path":"${metrics.getMappedPath()?json_string}"
  </#if>
  <#if metrics.getUserAgent()?? && pipeline?has_content>
  ,"user-agent":"${metrics.getUserAgent()?json_string}"
  <#else>
  ,"user-agent":""
  </#if>
  <#if requestContentLength??>
  ,"request-content-length":${requestContentLength}
  </#if>
  ,"request-ended":"${metrics.isRequestEnded()?c}"
  <#if connectionPhase??>
  ,"connection-phase":"${connectionPhase?json_string}"
  </#if>
  <#if metrics.getEntrypointId()??>
    ,"entrypoint-id":"${metrics.getEntrypointId()?json_string}"
  </#if>
  <#if metrics.getEndpoint()??>
  ,"endpoint":"${metrics.getEndpoint()?json_string}"
  </#if>
  <#if endpointResponseTimeMs??>
  ,"endpoint-response-time-ms":${endpointResponseTimeMs}
  </#if>
  <#if endpointResponseTtfbMs??>
  ,"endpoint-response-ttfb-ms":${endpointResponseTtfbMs}
  </#if>
  <#if endpointConnectTimeMs??>
  ,"endpoint-connect-time-ms":${endpointConnectTimeMs}
  </#if>
  <#if endpointResponseTimeNs??>
  ,"endpoint-response-time-ns":${endpointResponseTimeNs}
  </#if>
  <#if endpointResponseTtfbNs??>
  ,"endpoint-response-ttfb-ns":${endpointResponseTtfbNs}
  </#if>
  <#if endpointConnectTimeNs??>
  ,"endpoint-connect-time-ns":${endpointConnectTimeNs}
  </#if>
  <#if metrics.getStatus()??>
  ,"status":${metrics.getStatus()}
  </#if>
  <#if responseContentLength??>
  ,"response-content-length":${responseContentLength}
  </#if>
  <#if gatewayResponseTimeMs??>
  ,"gateway-response-time-ms":${gatewayResponseTimeMs}
  </#if>
  <#if gatewayLatencyMs??>
  ,"gateway-latency-ms":${gatewayLatencyMs}
  </#if>
  <#if gatewayResponseTimeNs??>
  ,"gateway-response-time-ns":${gatewayResponseTimeNs}
  </#if>
  <#if gatewayLatencyNs??>
  ,"gateway-latency-ns":${gatewayLatencyNs}
  </#if>
  <#if metrics.getUser()??>
  ,"user":"${metrics.getUser()?json_string}"
  </#if>
  <#if metrics.getSecurityType()??>
  ,"security-type":"${metrics.getSecurityType()?json_string}"
  </#if>
  <#if metrics.getSecurityToken()??>
  ,"security-token":"${metrics.getSecurityToken()?json_string}"
  </#if>
  <#if metrics.getFailure()??>
  <#if metrics.getFailure().getKey()??>
  ,"error-key":"${metrics.getFailure().getKey()?json_string}"
  </#if>
  <#if metrics.getFailure().getMessage()??>
  ,"error-message":"${metrics.getFailure().getMessage()?json_string}"
  </#if>
  <#if metrics.getFailure().getComponentType()??>
  ,"error-component-type":"${metrics.getFailure().getComponentType()?json_string}"
  </#if>
  <#if metrics.getFailure().getComponentName()??>
  ,"error-component-name":"${metrics.getFailure().getComponentName()?json_string}"
  </#if>
  </#if>
  <#if metrics.getWarnings()?? && metrics.getWarnings()?has_content>
  ,"warnings": [
  <#list metrics.getWarnings() as warning>
    {
      "key":"${warning.getKey()?json_string}",
      "message":"${warning.getMessage()?json_string}",
      "component-type":"${warning.getComponentType()?json_string}",
      "component-name":"${warning.getComponentName()?json_string}"
    }<#sep>,
  </#list>
  ]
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

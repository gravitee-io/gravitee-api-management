<#if index??>
{ "${bulkOperation?json_string}" : { "_index" : "${index?json_string}", "_id" : "${metrics.getRequestId()?json_string}"<#if pipeline??>, "pipeline" : "${pipeline?json_string}"</#if>} }
</#if>
<@compress single_line=true>
{
  "gateway":"${gateway?json_string}"
  ,"@timestamp":"${@timestamp?json_string}"
  <#if !index??>
  ,"type": "request"
  ,"date" : "${date?json_string}"
  ,"_id" : "${metrics.getRequestId()?json_string}"
  </#if>
  ,"transaction":"${metrics.getTransactionId()?json_string}"
  ,"method":${metrics.getHttpMethod().code()?c}
  ,"uri":"${metrics.getUri()?json_string}"
  ,"status":${metrics.getStatus()}
  ,"response-time":${metrics.getProxyResponseTimeMs()}
  <#if apiResponseTime??>
    ,"api-response-time":${apiResponseTime}
  </#if>
  <#if proxyLatency??>
  ,"proxy-latency":${proxyLatency}
  </#if>
  <#if requestContentLength??>
  ,"request-content-length":${requestContentLength}
  </#if>
  <#if responseContentLength??>
  ,"response-content-length":${responseContentLength}
  </#if>
  <#if metrics.getPlan()??>
  ,"plan":"${metrics.getPlan()?json_string}"
  </#if>
  <#if metrics.getApi()??>
  ,"api":"${metrics.getApi()?json_string}"
  </#if>
  <#if metrics.getApiName()??>
  ,"api-name":"${metrics.getApiName()?json_string}"
  </#if>
  <#if metrics.getOrganizationId()??>
    ,"org-id":"${metrics.getOrganizationId()?json_string}"
  </#if>
  <#if metrics.getEnvironmentId()??>
    ,"env-id":"${metrics.getEnvironmentId()?json_string}"
  </#if>
  <#if metrics.getApplication()??>
  ,"application":"${metrics.getApplication()?json_string}"
  </#if>
  ,"local-address":"${metrics.getLocalAddress()?json_string}"
  ,"remote-address":"${metrics.getRemoteAddress()?json_string}"
  <#if metrics.getEndpoint()??>
  ,"endpoint":"${metrics.getEndpoint()?json_string}"
  </#if>
  <#if metrics.getTenant()??>
  ,"tenant":"${metrics.getTenant()?json_string}"
  </#if>
  <#if metrics.getPath()??>
  ,"path":"${metrics.getPath()?json_string}"
  </#if>
  <#if metrics.getMappedPath()??>
  ,"mapped-path":"${metrics.getMappedPath()?json_string}"
  </#if>
  <#if metrics.getHost()??>
  ,"host":"${metrics.getHost()?json_string}"
  </#if>
  <#if metrics.getUserAgent()?? && pipeline?has_content>
  ,"user-agent":"${metrics.getUserAgent()?json_string}"
  <#else>
  ,"user-agent":""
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
  <#if metrics.getSubscription()??>
  ,"subscription":"${metrics.getSubscription()?json_string}"
  </#if>
  <#if metrics.getZone()??>
  ,"zone":"${metrics.getZone()?json_string}"
  </#if>
  <#if metrics.getFailure()??>
  <#if metrics.getFailure().getKey()??>
  ,"error-key":"${metrics.getFailure().getKey()?json_string}"
  </#if>
  <#if metrics.getFailure().getMessage()??>
  ,"message":"${metrics.getFailure().getMessage()?json_string}"
  </#if>
  <#if metrics.getFailure().getComponentType()??>
  ,"error-component-type":"${metrics.getFailure().getComponentType()?json_string}"
  </#if>
  <#if metrics.getFailure().getComponentName()??>
  ,"error-component-name":"${metrics.getFailure().getComponentName()?json_string}"
  </#if>
  </#if>
  <#if metrics.getWarnings()?? && metrics.getWarnings()?size gt 0>
  ,"warnings": [
    <#list metrics.getWarnings() as warning>
    {
      <#if warning.getKey()??>
      "key":"${warning.getKey()?json_string}"
      </#if>
      <#if warning.getMessage()??>
      ,"message":"${warning.getMessage()?json_string}"
      </#if>
      <#if warning.getComponentType()??>
      ,"component-type":"${warning.getComponentType()?json_string}"
      </#if>
      <#if warning.getComponentName()??>
      ,"component-name":"${warning.getComponentName()?json_string}"
      </#if>
    }<#sep>,</#sep>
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

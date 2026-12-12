<#-- @ftlvariable name="index" type="java.lang.String" -->
<#-- @ftlvariable name="@timestamp" type="java.lang.String" -->
<#-- @ftlvariable name="log" type="io.gravitee.reporter.api.v4.log.Log" -->
<#-- @ftlvariable name="documentId" type="java.lang.String" -->
<#-- @ftlvariable name="connectionPhase" type="java.lang.String" -->

<#if index??>
{ "${bulkOperation?json_string}" : { "_index" : "${index?json_string}", "_id" : "${documentId?json_string}" } }
</#if>
<@compress single_line=true>
{
  "@timestamp":"${@timestamp?json_string}"
  <#if !index??>
  ,"type": "v4-log"
  ,"date" : "${date?json_string}"
  ,"_id" : "${documentId?json_string}"
  </#if>
  ,"api-id":"${log.getApiId()?json_string}"
  ,"api-name":"${log.getApiName()?json_string}"
  <#if log.getApiProductId()??>
  ,"api-product-id":"${log.getApiProductId()?json_string}"
  </#if>
  ,"request-id":"${log.getRequestId()?json_string}"
  <#assign traceId = (log.getEntrypointRequest().getTraceId())!(log.getEndpointRequest().getTraceId())!(log.getEntrypointResponse().getTraceId())!(log.getEndpointResponse().getTraceId())!"">
  <#if traceId?has_content>
  ,"trace-id":"${traceId?json_string}"
  </#if>
  <#assign spanId = (log.getEntrypointRequest().getSpanId())!(log.getEndpointRequest().getSpanId())!(log.getEntrypointResponse().getSpanId())!(log.getEndpointResponse().getSpanId())!"">
  <#if spanId?has_content>
  ,"span-id":"${spanId?json_string}"
  </#if>
  <#if log.getClientIdentifier()??>
  ,"client-identifier":"${log.getClientIdentifier()?json_string}"
  </#if>
  <#if log.getApplicationId()??>
  ,"application-id":"${log.getApplicationId()?json_string}"
  </#if>
  <#if log.getApplicationName()??>
  ,"application-name":"${log.getApplicationName()?json_string}"
  </#if>
  <#if log.getPlanId()??>
  ,"plan-id":"${log.getPlanId()?json_string}"
  </#if>
  <#if log.getSubscriptionId()??>
  ,"subscription-id":"${log.getSubscriptionId()?json_string}"
  </#if>
  <#if log.getErrorKey()??>
  ,"error-key":"${log.getErrorKey()?json_string}"
  </#if>
  <#if log.getErrorMessage()??>
  ,"error-message":"${log.getErrorMessage()?json_string}"
  </#if>
  ,"request-ended":"${log.isRequestEnded()?c}"
  <#if connectionPhase??>
  ,"connection-phase":"${connectionPhase?json_string}"
  </#if>
  <#if log.getEntrypointRequest()??>
  ,"entrypoint-request": {
  "method":"${log.getEntrypointRequest().getMethod()?json_string}",
  "uri":"${log.getEntrypointRequest().getUri()?json_string}"
    <#if log.getEntrypointRequest().getBody()??>
    ,"body":"${log.getEntrypointRequest().getBody()?json_string}"
    </#if>
    <#if log.getEntrypointRequest().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getEntrypointRequest().getHeaders()??>
    ,"headers":{
      <#list log.getEntrypointRequest().getHeaders() as headerKey, headerValue>
        "${headerKey?json_string}": [
        <#list headerValue as value>
          <#if value??>
            "${value?json_string}"
            <#sep>,</#sep>
          </#if>
        </#list>
      ]
        <#sep>,</#sep>
      </#list>
    }
    </#if>
  }
  </#if>
  <#if log.getEntrypointResponse()??>
  ,"entrypoint-response": {
  "status":${log.getEntrypointResponse().getStatus()}
    <#if log.getEntrypointResponse().getBody()??>
    ,"body":"${log.getEntrypointResponse().getBody()?json_string}"
    </#if>
    <#if log.getEntrypointResponse().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getEntrypointResponse().getHeaders()??>
    ,"headers":{
      <#list log.getEntrypointResponse().getHeaders() as headerKey, headerValue>
        "${headerKey?json_string}": [
        <#list headerValue as value>
          <#if value??>
            "${value?json_string}"
            <#sep>,</#sep>
          </#if>
        </#list>
      ]
        <#sep>,</#sep>
      </#list>
    }
    </#if>
  }
  </#if>
  <#if log.getEndpointRequest()??>
  ,"endpoint-request": {
  "method":"${log.getEndpointRequest().getMethod()?json_string}",
  "uri":"${log.getEndpointRequest().getUri()?json_string}"
    <#if log.getEndpointRequest().getBody()??>
    ,"body":"${log.getEndpointRequest().getBody()?json_string}"
    </#if>
    <#if log.getEndpointRequest().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getEndpointRequest().getHeaders()??>
    ,"headers":{
      <#list log.getEndpointRequest().getHeaders() as headerKey, headerValue>
        "${headerKey?json_string}": [
        <#list headerValue as value>
          <#if value??>
          "${value?json_string}"
            <#sep>,</#sep>
          </#if>
        </#list>
      ]
        <#sep>,</#sep>
      </#list>
    }
    </#if>
  }
  </#if>
  <#if log.getEndpointResponse()??>
  ,"endpoint-response": {
  "status":${log.getEndpointResponse().getStatus()}
    <#if log.getEndpointResponse().getBody()??>
    ,"body":"${log.getEndpointResponse().getBody()?json_string}"
    </#if>
    <#if log.getEndpointResponse().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getEndpointResponse().getHeaders()??>
    ,"headers":{
      <#list log.getEndpointResponse().getHeaders() as headerKey, headerValue>
        "${headerKey?json_string}": [
        <#list headerValue as value>
          <#if value??>
          "${value?json_string}"
            <#sep>,</#sep>
          </#if>
        </#list>
      ]
        <#sep>,</#sep>
      </#list>
    }
    </#if>
  }
  </#if>
}</@compress>

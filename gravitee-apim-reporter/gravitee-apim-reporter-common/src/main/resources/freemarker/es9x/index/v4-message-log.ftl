<#-- @ftlvariable name="index" type="java.lang.String" -->
<#-- @ftlvariable name="@timestamp" type="java.lang.String" -->
<#-- @ftlvariable name="log" type="io.gravitee.reporter.api.v4.log.MessageLog" -->
<#if index??>
{ "index" : { "_index" : "${index?json_string}", "_id" : "${log.getCorrelationId()?json_string}-${log.getConnectorType().getLabel()?json_string}" } }
</#if>
<@compress single_line=true>
{
  "@timestamp":"${@timestamp?json_string}"
  <#if !index??>
  ,"_id": "${log.getCorrelationId()?json_string}-${log.getConnectorType().getLabel()?json_string}"
  ,"type": "v4-message-log"
  ,"date" : "${date?json_string}"
  </#if>
  ,"api-id":"${log.getApiId()?json_string}"
  ,"api-name":"${log.getApiName()?json_string}"
  ,"request-id":"${log.getRequestId()?json_string}"
  <#if log.getClientIdentifier()??>
  ,"client-identifier":"${log.getClientIdentifier()?json_string}"
  </#if>
  ,"correlation-id":"${log.getCorrelationId()?json_string}"
  <#if log.getParentCorrelationId()??>
  ,"parent-correlation-id":"${log.getParentCorrelationId()?json_string}"
  </#if>
  ,"operation":"${log.getOperation().getLabel()?json_string}"
  ,"connector-type":"${log.getConnectorType().getLabel()?json_string}"
  ,"connector-id":"${log.getConnectorId()?json_string}"
  ,"message": {
    "id":"${((log.getMessage().getId())!)?json_string}"
    <#if log.getMessage().isError()>
    ,"error":"${log.getMessage().isError()?c}"
    </#if>
    <#if log.getMessage().getPayload()??>
    ,"payload":"${log.getMessage().getPayload()?json_string}"
    </#if>
    <#if log.getMessage().getHeaders()??>
    ,"headers":{
      <#list log.getMessage().getHeaders() as headerKey, headerValue>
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
    <#if log.getMessage().getMetadata()??>
    ,"metadata":{
    <#list log.getMessage().getMetadata() as metadataKey, metadataValue>
      "${metadataKey?json_string}": "${metadataValue?json_string}"
      <#sep>,</#sep>
    </#list>
    }
    </#if>
  }
}</@compress>

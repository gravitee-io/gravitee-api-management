<#-- @ftlvariable name="index" type="java.lang.String" -->
<#-- @ftlvariable name="@timestamp" type="java.lang.String" -->
<#-- @ftlvariable name="date" type="java.lang.String" -->
<#-- @ftlvariable name="log" type="io.gravitee.reporter.api.log.Log" -->
<#if index??>
{ "${bulkOperation?json_string}" : { "_index" : "${index?json_string}", "_id" : "${log.getRequestId()?json_string}" } }
</#if>
<@compress single_line=true>
{
  "@timestamp":"${@timestamp?json_string}",
  <#if !index??>
    "type": "log",
    "date" : "${date?json_string}",
    "_id" : "${log.getRequestId()?json_string}",
  </#if>
  "api":"${log.getApi()?json_string}",
  "api-name":"${log.getApiName()?json_string}"
  <#if log.getClientRequest()??>
  ,"client-request": {
  "method":"${log.getClientRequest().getMethod()?json_string}",
  "uri":"${log.getClientRequest().getUri()?json_string}"
    <#if log.getClientRequest().getBody()??>
    ,"body":"${log.getClientRequest().getBody()?json_string}"
    </#if>
    <#if log.getClientRequest().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getClientRequest().getHeaders()??>
    ,"headers":{
      <#--noinspection FtlTypesInspection-->
      <#list log.getClientRequest().getHeaders() as headerKey, headerValue>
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
  <#if log.getClientResponse()??>
  ,"client-response": {
  "status":${log.getClientResponse().getStatus()}
    <#if log.getClientResponse().getBody()??>
    ,"body":"${log.getClientResponse().getBody()?json_string}"
    </#if>
    <#if log.getClientResponse().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getClientResponse().getHeaders()??>
    ,"headers":{
      <#list log.getClientResponse().getHeaders() as headerKey, headerValue>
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
  <#if log.getProxyRequest()??>
  ,"proxy-request": {
  "method":"${log.getProxyRequest().getMethod()?json_string}",
  "uri":"${log.getProxyRequest().getUri()?json_string}"
    <#if log.getProxyRequest().getBody()??>
    ,"body":"${log.getProxyRequest().getBody()?json_string}"
    </#if>
    <#if log.getProxyRequest().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getProxyRequest().getHeaders()??>
    ,"headers":{
      <#list log.getProxyRequest().getHeaders() as headerKey, headerValue>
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
  <#if log.getProxyResponse()??>
  ,"proxy-response": {
  "status":${log.getProxyResponse().getStatus()}
    <#if log.getProxyResponse().getBody()??>
    ,"body":"${log.getProxyResponse().getBody()?json_string}"
    </#if>
    <#if log.getProxyResponse().isBodyTruncated()>
    ,"body-truncated":true
    </#if>
    <#if log.getProxyResponse().getHeaders()??>
    ,"headers":{
      <#list log.getProxyResponse().getHeaders() as headerKey, headerValue>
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

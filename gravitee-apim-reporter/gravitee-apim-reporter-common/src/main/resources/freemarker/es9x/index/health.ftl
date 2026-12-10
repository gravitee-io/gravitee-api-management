<#ftl output_format="JSON">
<#-- @ftlvariable name="index" type="java.lang.String" -->
<#-- @ftlvariable name="@timestamp" type="java.lang.String" -->
<#-- @ftlvariable name="gateway" type="java.lang.String" -->
<#-- @ftlvariable name="date" type="java.lang.String" -->
<#-- @ftlvariable name="status" type="io.gravitee.reporter.api.health.EndpointStatus" -->
<#macro stringOrNull data="">
    <#if data != "">
    "${data?json_string}"<#else>
    null</#if>
</#macro>
<#if index??>
{ "${bulkOperation?json_string}" : { "_index" : "${index?json_string}", "_id" : "${status.getId()?json_string}" } }
</#if>
<#--noinspection FtlReferencesInspection-->
<@compress single_line=true>
{
    "@timestamp":"${@timestamp?json_string}",
<#if !index??>
    "type": "health",
    "date" : "${date?json_string}",
    "_id" : "${status.getId()?json_string}",
</#if>
    "api":"${status.getApi()?json_string}",
    "api-name":"${status.getApiName()?json_string}",
    "endpoint":"${status.getEndpoint()?json_string}",
    "available":${status.isAvailable()?c},
    "response-time":${status.getResponseTime()},
    "success":${status.isSuccess()?c},
    "state":${status.getState()},
    "transition":${status.isTransition()?c},
    "steps": [
<#list status.getSteps() as step>
        {"name": "${step.getName()?json_string}",
        "success":${step.isSuccess()?c},
        "request": {
            "uri":"${step.getRequest().getUri()?json_string}",
            "method":"${step.getRequest().getMethod()?json_string}"
            <#if step.getRequest().getBody()??>
            ,"body":"${step.getRequest().getBody()?json_string}"
            </#if>
            <#if step.getRequest().getHeaders()??>
            ,"headers":{
                <#list step.getRequest().getHeaders() as headerKey, headerValue>
                    "${headerKey?json_string}": [
                    <#list headerValue as value>
                        "${value?json_string}"
                        <#sep>,</#sep>
                    </#list>
                    ]
                    <#sep>,</#sep>
                </#list>
            }
            </#if>
        },
        "response": {
            "status":${step.getResponse().getStatus()}
            <#if step.getResponse().getBody()??>
            ,"body":"${step.getResponse().getBody()?json_string}"
            </#if>
            <#if step.getResponse().getHeaders()??>
            ,"headers":{
                <#--noinspection FtlTypesInspection-->
                <#list step.getResponse().getHeaders() as headerKey, headerValue>
                    "${headerKey?json_string}": [
                    <#list headerValue as value>
                        "${value?json_string}"
                        <#sep>,</#sep>
                    </#list>
                    ]
                    <#sep>,</#sep>
                </#list>
            }
            </#if>
        },
        "response-time":${step.getResponseTime()},
        "message":<@stringOrNull data=step.getMessage()/>
    }<#sep>,</#sep>
</#list>],
    "gateway":"${gateway?json_string}"
}</@compress>

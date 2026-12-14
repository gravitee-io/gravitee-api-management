<#ftl output_format="JSON">
<#-- @ftlvariable name="metrics" type="io.gravitee.reporter.api.v4.metric.event.BaseEventMetrics" -->
<#macro baseEventMetrics metrics @timestamp index="" date="">
<#if index?has_content>
    { "create": { "_index": "${index?json_string}" } }
</#if>
<#--noinspection FtlReferencesInspection-->
<@compress single_line=true>
{
    "@timestamp": "${@timestamp?json_string}"
    <#if !index?has_content>
    ,"type": "event-metrics"
    ,"date": "${date?json_string}"
    </#if>
    ,"gw-id": "${metrics.getGatewayId()?json_string}"
    ,"org-id": "${metrics.getOrganizationId()?json_string}"
    ,"env-id": "${metrics.getEnvironmentId()?json_string}"
    ,"api-id": "${metrics.getApiId()?json_string}"
    <#if metrics.getPlanId()??>
    ,"plan-id": "${metrics.getPlanId()?json_string}"
    </#if>
    <#if metrics.getApplicationId()??>
    ,"app-id": "${metrics.getApplicationId()?json_string}"
    </#if>
    ,"doc-type": "${metrics.getDocumentType()?json_string}"
    <#nested/>
}</@compress>
</#macro>

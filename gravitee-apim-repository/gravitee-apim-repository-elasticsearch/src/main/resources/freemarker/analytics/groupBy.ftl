{
  "size": 0,
  "query": {
    "bool": {
      "filter": [
<#if query.terms()?has_content>
        {
          "bool": {
            "should": [
            <#list query.terms() as terms>
              <#if terms.values()?has_content>
              {
                "terms": {
                  "${terms.field()?json_string}": [<#list terms.values() as value>"${value?json_string}"<#sep>,</#sep></#list>]
                }
              }
              <#else>
              { "match_none": {} }
              </#if>
              <#sep>,</#sep>
            </#list>
            ]
          }
        },
</#if>
<#if query.query()?has_content>
        {
          "query_string": {
            "query": "${filter}"
          }
        },
</#if>
<#if query.root()?has_content>
        {
          "term": {
            "${query.root().field()?json_string}": "${query.root().id()?json_string}"
          }
        },
</#if>
        {
          "range": {
            "@timestamp": {
              "gte": ${query.timeRange().range().from()},
              "lte": ${query.timeRange().range().to()}
            }
          }
        }
      ]
    }
  },
  "aggregations": {

<#if query.groups()?has_content>
      "by_${query.field()?json_string}_range": {
        "range":{
          "field":"${query.field()?json_string}",
          "ranges":[
  <#list query.groups() as range>
            {
              "from":${range.from()},
    <#if query.field() == 'status'>
              "to":${range.to() + 1}
    <#else>
              "to":${range.to()}
    </#if>
            }
    <#sep>,</#sep>
  </#list>
          ]}
<#else>
      "by_${query.field()?json_string}": {
        "terms":{
          "field":"${query.field()?json_string}",
          "size": 1000
  <#if query.sort()?has_content>
          ,"order": {
            "${query.sort().getField()?json_string}":"${query.sort().getOrder()?lower_case}"
          }
        },
        "aggregations":{
      <#switch query.sort().getType().name()>
          <#case "AVG">
          "${query.sort().getField()?json_string}":{
            "avg":{
              "field":"${query.sort().getField()?json_string}"
            }
          }
          <#break>
          <#default>
              <#break>
      </#switch>
  </#if>
      }
</#if>
    }
  }
}

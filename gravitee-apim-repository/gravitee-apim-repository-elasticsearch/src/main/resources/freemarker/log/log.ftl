<#ftl output_format="JSON">
{
  "from": ${(query.page() - 1) * query.size()},
  "size": ${query.size()},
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
  }
  <#if query.sort()?has_content>
  ,"sort": [
    {
      "${query.sort().getField()?json_string}": {
        "order": "${query.sort().getOrder()?lower_case}"
      }
    }
  ]
  </#if>
}

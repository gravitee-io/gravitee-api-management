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
        }<#if query.timeRange()?has_content>,</#if>
</#if>
<#if query.timeRange()?has_content>
        {
          "range": {
            "@timestamp": {
              "gte": ${query.timeRange().range().from()},
              "lte": ${query.timeRange().range().to()}
            }
          }
        }
</#if>
      ]
    }
  },
  "aggregations" : {
    "by_${query.field()?json_string}": {
      "stats": {"field": "${query.field()?json_string}"}
    }
  }
}

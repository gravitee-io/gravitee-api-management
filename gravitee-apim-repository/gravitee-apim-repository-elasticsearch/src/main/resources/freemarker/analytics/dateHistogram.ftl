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
              "gte": ${roundedFrom},
              "lte": ${roundedTo}
            }
          }
        }
      ]
    }
  },
  "aggregations": {
    "by_date": {
      "date_histogram": {
        "field": "@timestamp",
<#if useFixedInterval??>
        "fixed_interval": "${query.timeRange().interval().toMillis()}ms",
<#else>
        "interval": "${query.timeRange().interval().toMillis()}ms",
</#if>
        "min_doc_count": 0,
        "extended_bounds": {
          "min": ${roundedFrom},
          "max": ${roundedTo}
        }
      }
<#if query.aggregations()?has_content>
      ,
      "aggregations": {
  <#list query.aggregations() as aggregation>
    <#switch aggregation.type()>
      <#case "FIELD">
      "by_${aggregation.field()?json_string}": {
        "terms": {
          "field": "${aggregation.field()?json_string}"
           <#if aggregation.size()?has_content>
           ,
            "size": "${aggregation.size()}"
           </#if>
        }
      }
        <#break>
      <#default>
      "${aggregation.type()?lower_case}_${aggregation.field()?json_string}": {
        "${aggregation.type()?lower_case}": {
        "field": "${aggregation.field()?json_string}"
        }
      }
        <#break>
    </#switch>
    <#sep>,</#sep>
  </#list>
      }
</#if>
    }
  }
}

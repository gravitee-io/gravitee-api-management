<#ftl output_format="JSON">
{
  "size" : 0,
  "query" : {
    "bool" : {
      "filter" : [
        {
          "term" : {
            "api" : {
              "value" : "${query.root().id()?json_string}"
            }
          }
        },
        {
          "range": {
            "@timestamp": {
              "gte": ${roundedFrom},
              "lte": ${roundedTo}
            }
          }
        }
      ],
      "adjust_pure_negative" : true
    }
  },
  "aggregations" : {
    "by_date" : {
      "date_histogram" : {
        "field" : "@timestamp",
<#if useFixedInterval??>
        "fixed_interval": "${query.timeRange().interval().toMillis()}ms",
<#else>
        "interval": "${query.timeRange().interval().toMillis()}ms",
</#if>
        "order" : {
          "_key" : "asc"
        },
        "keyed" : false,
        "min_doc_count" : 0,
        "extended_bounds" : {
          "min" : ${roundedFrom},
          "max" : ${roundedTo}
        }
      }
<#if query.aggregations()?has_content>
      ,
      "aggregations": {
  <#list query.aggregations() as aggregation>
    <#switch aggregation.type()>
      <#case "AVG">
      "avg_${aggregation.field()?json_string}": {
        "avg": {
          "field": "${aggregation.field()?json_string}"
        }
      }
        <#break>
      <#case "FIELD">
      "by_${aggregation.field()?json_string}": {
        "terms": {
          "field": "${aggregation.field()?json_string}",
          "size": 100
        }
      }
        <#break>
      <#default>
        <#break>
    </#switch>
    <#sep>,</#sep>
  </#list>
      }
</#if>
    }
  }
}

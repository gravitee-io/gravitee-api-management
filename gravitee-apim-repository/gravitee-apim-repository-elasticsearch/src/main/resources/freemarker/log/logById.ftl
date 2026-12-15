<#ftl output_format="JSON">
{
  "query": {
    "term": {
      "_id": "${requestId?json_string}"
    }
  }
}
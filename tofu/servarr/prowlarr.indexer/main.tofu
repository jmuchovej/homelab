terraform {
  required_providers {
    prowlarr = { source = "devopsarr/prowlarr" }
  }
}

data "prowlarr_indexer_schema" "schema" {
  name = var.name
}

resource "prowlarr_indexer" "indexer" {
  enable          = true
  name            = var.name
  implementation  = data.prowlarr_indexer_schema.schema.implementation
  config_contract = data.prowlarr_indexer_schema.schema.config_contract
  protocol        = data.prowlarr_indexer_schema.schema.protocol
  fields = toset(concat(
    [{
      name       = "baseUrl",
      text_value = tolist(data.prowlarr_indexer_schema.schema.indexer_urls)[0],
    }],
    var.fields
  ))
  tags = var.tags
}

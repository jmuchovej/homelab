variable "name" {
  description = "Indexer name."
  type        = string
}

variable "tags" {
  description = "Indexer's Prowlarr Tags."
  type        = list(number)
}

variable "fields" {
  description = "Fields to complete in the UI."
  type        = list(any)
  default     = []
}

variable "domain" {
  description = "Domain name"
  type = object({
    root = string
    dc   = string
    cf   = any
  })
}

variable "username" {
  description = "Username for proxy/auth"
  type        = string
  sensitive   = true
}
variable "password" {
  description = "Password for proxy/auth"
  type        = string
  sensitive   = true
}

variable "urls" {
  description = "URLS for applications"
  type = object({
    radarr      = string
    sonarr      = string
    lidarr      = string
    readarr     = string
    prowlarr    = string
    qbittorrent = string
  })
  sensitive = true
}

variable "api-keys" {
  description = "API keys for applications"
  type = object({
    radarr   = string
    sonarr   = string
    lidarr   = string
    readarr  = string
    prowlarr = string
  })
  sensitive = true
}

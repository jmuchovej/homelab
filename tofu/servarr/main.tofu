terraform {
  required_providers {
    sonarr   = { source = "devopsarr/sonarr" }
    radarr   = { source = "devopsarr/radarr" }
    lidarr   = { source = "devopsarr/lidarr" }
    readarr  = { source = "devopsarr/readarr" }
    prowlarr = { source = "devopsarr/prowlarr" }
  }
}

provider "radarr" {
  url     = "https://${var.urls.radarr}"
  api_key = var.api-keys.radarr
}
provider "sonarr" {
  url     = "https://${var.urls.sonarr}"
  api_key = var.api-keys.sonarr
}
provider "lidarr" {
  url     = "https://${var.urls.lidarr}"
  api_key = var.api-keys.lidarr
}
provider "readarr" {
  url     = "https://${var.urls.readarr}"
  api_key = var.api-keys.readarr
}
provider "prowlarr" {
  url     = "https://${var.urls.prowlarr}"
  api_key = var.api-keys.prowlarr
}

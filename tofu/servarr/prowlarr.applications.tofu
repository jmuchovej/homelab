resource "prowlarr_application_radarr" "radarr" {
  name         = "Radarr"
  sync_level   = "fullSync"
  prowlarr_url = "https://${var.urls.prowlarr}"
  base_url     = "https://${var.urls.radarr}"
  api_key      = var.api-keys.radarr
  tags         = [resource.prowlarr_tag.radarr.id, ]
}

resource "prowlarr_application_sonarr" "sonarr-1080p" {
  name         = "Sonarr"
  sync_level   = "fullSync"
  prowlarr_url = "https://${var.urls.prowlarr}"
  base_url     = "https://${var.urls.sonarr}"
  api_key      = var.api-keys.sonarr
  tags         = [resource.prowlarr_tag.sonarr.id, ]
}

resource "prowlarr_application_lidarr" "lidarr" {
  name         = "Lidarr"
  sync_level   = "fullSync"
  prowlarr_url = "https://${var.urls.prowlarr}"
  base_url     = "https://${var.urls.lidarr}"
  api_key      = var.api-keys.lidarr
  tags         = [resource.prowlarr_tag.lidarr.id, ]
}

resource "prowlarr_application_readarr" "readarr" {
  name         = "Readarr"
  sync_level   = "fullSync"
  prowlarr_url = "https://${var.urls.prowlarr}"
  base_url     = "https://${var.urls.readarr}"
  api_key      = var.api-keys.readarr
  tags         = [resource.prowlarr_tag.readarr.id, ]
}

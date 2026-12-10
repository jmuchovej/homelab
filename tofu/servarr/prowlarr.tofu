resource "prowlarr_tag" "radarr" {
  label = "radarr"
}

resource "prowlarr_tag" "sonarr" {
  label = "sonarr"
}

resource "prowlarr_tag" "lidarr" {
  label = "lidarr"
}

resource "prowlarr_tag" "readarr" {
  label = "readarr"
}

resource "prowlarr_download_client_qbittorrent" "prowlarr" {
  enable   = true
  priority = 1
  name     = "qBittorrent"
  host     = var.urls.qbittorrent
  username = var.username
  password = var.password
  use_ssl  = true
  url_base = "/"
  port     = 443
}

resource "prowlarr_host" "prowlarr" {
  launch_browser  = false
  port            = 9696
  url_base        = ""
  bind_address    = "*"
  application_url = "https://${var.urls.prowlarr}"
  instance_name   = "Prowlarr"
  proxy = {
    enabled = false
  }
  ssl = {
    enabled                = false
    certificate_validation = "enabled"
  }
  logging = {
    log_level      = "info"
    log_size_limit = 10
  }
  backup = {
    folder    = "/var/lib/prowlarr/backup"
    interval  = 2
    retention = 28
  }
  authentication = {
    method   = "external"
    username = var.username
    password = var.password
    required = "enabled"
  }
  update = {
    mechanism = "docker"
    branch    = "develop"
  }
}

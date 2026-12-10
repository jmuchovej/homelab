data "sonarr_quality" "bluray-2160p" {
  name = "Bluray-2160p"
}

data "sonarr_quality" "webdl-2160p" {
  name = "WEBDL-2160p"
}

data "sonarr_quality" "webrip-2160p" {
  name = "WEBRip-2160p"
}

data "sonarr_quality" "bluray-1080p" {
  name = "Bluray-1080p"
}

data "sonarr_quality" "webdl-1080p" {
  name = "WEBDL-1080p"
}

data "sonarr_quality" "webrip-1080p" {
  name = "WEBRip-1080p"
}

data "sonarr_quality" "bluray-720p" {
  name = "Bluray-720p"
}

data "sonarr_quality" "webdl-720p" {
  name = "WEBDL-720p"
}

data "sonarr_quality" "webrip-720p" {
  name = "WEBRip-720p"
}

resource "sonarr_download_client_qbittorrent" "sonarr" {
  enable         = true
  priority       = 1
  name           = "qBittorrent"
  host           = "qbittorrent.media.svc.cluster.local"
  username       = var.username
  password       = var.password
  use_ssl        = false
  url_base       = "/"
  port           = 8080
  tv_category    = "sonarr"
  first_and_last = true
}

resource "sonarr_media_management" "sonarr" {
  chmod_folder                = "750"
  chown_group                 = "911"
  create_empty_folders        = true
  delete_empty_folders        = false
  download_propers_repacks    = "preferAndUpgrade"
  enable_media_info           = true
  episode_title_required      = "always"
  extra_file_extensions       = "srt"
  file_date                   = "utcAirDate"
  hardlinks_copy              = true
  import_extra_files          = false
  minimum_free_space          = 100
  recycle_bin_days            = 7
  recycle_bin_path            = ""
  rescan_after_refresh        = "always"
  set_permissions             = true
  skip_free_space_check       = false
  unmonitor_previous_episodes = false
}

resource "sonarr_naming" "sonarr" {
  colon_replacement_format   = 0 # delete
  multi_episode_style        = 5 # prefixed range
  rename_episodes            = true
  replace_illegal_characters = true
  specials_folder_format     = "Specials"
  standard_episode_format    = "S{season:00}E{episode:00}-{Episode-Title}-{Quality-Title}-{MediaInfo-VideoDynamicRange}-{MediaInfo-VideoCodec}-{MediaInfo-AudioCodec}"
  series_folder_format       = "{Series-Title}-{tvdb-{tvdbId}}"
  season_folder_format       = "Season-{season:00}"
  anime_episode_format       = "S{season:00}E{episode:00}-{Episode-Title}-{Quality-Title}-{MediaInfo-VideoDynamicRange}-{MediaInfo-VideoCodec}-{MediaInfo-AudioCodec}"
  daily_episode_format       = "{Air-Date}-{Episode-Title}-{Quality-Title}-{MediaInfo-VideoDynamicRange}-{MediaInfo-VideoCodec}-{MediaInfo-AudioCodec}"
}

resource "sonarr_root_folder" "s2160" {
  path = "/impulse/media/Series-2160p"
}
resource "sonarr_root_folder" "s1080" {
  path = "/impulse/media/Series-1080p"
}

resource "sonarr_quality_profile" "sonarr" {
  name            = "2160p"
  upgrade_allowed = true
  cutoff          = data.sonarr_quality.bluray-2160p.id

  quality_groups = [
    {
      qualities = [data.sonarr_quality.bluray-2160p]
    },
    {
      qualities = [data.sonarr_quality.bluray-1080p]
    },
    {
      qualities = [data.sonarr_quality.bluray-720p]
    },
    {
      id   = 1000
      name = "Web-2160p"
      qualities = [
        data.sonarr_quality.webdl-2160p,
        data.sonarr_quality.webrip-2160p,
      ]
    },
    {
      id   = 2000
      name = "Web-1080p"
      qualities = [
        data.sonarr_quality.webdl-1080p,
        data.sonarr_quality.webrip-1080p,
      ]
    },
    {
      id   = 3000
      name = "Web-720p"
      qualities = [
        data.sonarr_quality.webdl-720p,
        data.sonarr_quality.webrip-720p,
      ]
    },
  ]
}

resource "sonarr_host" "sonarr" {
  launch_browser  = false
  port            = 8989
  url_base        = ""
  bind_address    = "*"
  application_url = "https://${var.urls.sonarr}"
  instance_name   = "Sonarr"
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
    folder    = "/var/lib/sonarr/backup"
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

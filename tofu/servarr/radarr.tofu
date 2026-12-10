data "radarr_language" "english" {
  name = "English"
}

data "radarr_quality" "bluray-2160p" {
  name = "Bluray-2160p"
}

data "radarr_quality" "webdl-2160p" {
  name = "WEBDL-2160p"
}

data "radarr_quality" "webrip-2160p" {
  name = "WEBRip-2160p"
}

data "radarr_quality" "bluray-1080p" {
  name = "Bluray-1080p"
}

data "radarr_quality" "webdl-1080p" {
  name = "WEBDL-1080p"
}

data "radarr_quality" "webrip-1080p" {
  name = "WEBRip-1080p"
}

data "radarr_quality" "bluray-720p" {
  name = "Bluray-720p"
}

data "radarr_quality" "webdl-720p" {
  name = "WEBDL-720p"
}

data "radarr_quality" "webrip-720p" {
  name = "WEBRip-720p"
}

resource "radarr_download_client_qbittorrent" "radarr" {
  enable         = true
  priority       = 1
  name           = "qBittorrent"
  host           = "qbittorrent.media.svc.cluster.local"
  username       = var.username
  password       = var.password
  use_ssl        = false
  url_base       = "/"
  port           = 8080
  movie_category = "radarr"
  first_and_last = true
}

resource "radarr_media_management" "radarr" {
  auto_rename_folders                         = true
  auto_unmonitor_previously_downloaded_movies = false
  chmod_folder                                = "775"
  chown_group                                 = "568"
  copy_using_hardlinks                        = true
  create_empty_movie_folders                  = true
  delete_empty_folders                        = false
  download_propers_and_repacks                = "preferAndUpgrade"
  enable_media_info                           = true
  extra_file_extensions                       = "srt"
  file_date                                   = "release"
  import_extra_files                          = false
  minimum_free_space_when_importing           = 100000
  paths_default_static                        = false
  recycle_bin                                 = ""
  recycle_bin_cleanup_days                    = 7
  rescan_after_refresh                        = "always"
  set_permissions_linux                       = true
  skip_free_space_check_when_importing        = false
}

resource "radarr_naming" "radarr" {
  colon_replacement_format   = "delete"
  rename_movies              = true
  replace_illegal_characters = true
  standard_movie_format      = "{Movie-Title}-({Release-Year})-{tmdb-{TmdbId}}-{Quality-Title}-{MediaInfo-Simple}-{MediaInfo-VideoDynamicRange}"
  movie_folder_format        = "{Movie-Title}-({Release-Year})-{tmdb-{TmdbId}}"
}

resource "radarr_root_folder" "r2160" {
  path = "/impulse/media/Movies-2160p"
}
resource "radarr_root_folder" "r1080" {
  path = "/impulse/media/Movies-1080p"
}

resource "radarr_quality_profile" "radarr" {
  name            = "2160p"
  upgrade_allowed = true
  cutoff          = data.radarr_quality.bluray-2160p.id

  language = data.radarr_language.english

  quality_groups = [
    {
      qualities = [data.radarr_quality.bluray-2160p]
    },
    {
      qualities = [data.radarr_quality.bluray-1080p]
    },
    {
      qualities = [data.radarr_quality.bluray-720p]
    },
    {
      id   = 1000
      name = "Web-2160p"
      qualities = [
        data.radarr_quality.webdl-2160p,
        data.radarr_quality.webrip-2160p,
      ]
    },
    {
      id   = 2000
      name = "Web-1080p"
      qualities = [
        data.radarr_quality.webdl-1080p,
        data.radarr_quality.webrip-1080p,
      ]
    },
    {
      id   = 3000
      name = "Web-720p"
      qualities = [
        data.radarr_quality.webdl-720p,
        data.radarr_quality.webrip-720p,
      ]
    },
  ]
}

resource "radarr_host" "radarr" {
  launch_browser  = false
  port            = 7878
  url_base        = ""
  bind_address    = "*"
  application_url = "https://${var.urls.radarr}"
  instance_name   = "Radarr"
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
    folder    = "/var/lib/radarr/backup"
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

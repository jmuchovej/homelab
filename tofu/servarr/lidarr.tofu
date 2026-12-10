data "lidarr_primary_album_type" "ep" { name = "EP" }
data "lidarr_primary_album_type" "album" { name = "Album" }
data "lidarr_primary_album_type" "single" { name = "Single" }

data "lidarr_secondary_album_type" "remix" { name = "Remix" }
data "lidarr_secondary_album_type" "studio" { name = "Studio" }
data "lidarr_secondary_album_type" "mixtape" { name = "Mixtape/Street" }
data "lidarr_secondary_album_type" "soundtrack" { name = "Soundtrack" }

data "lidarr_release_status" "official" { name = "Official" }

resource "lidarr_metadata_profile" "standard" {
  name = "Standard"
  primary_album_types = [
    data.lidarr_primary_album_type.ep.id,
    data.lidarr_primary_album_type.album.id,
    data.lidarr_primary_album_type.single.id,
  ]
  secondary_album_types = [
    data.lidarr_secondary_album_type.remix.id,
    data.lidarr_secondary_album_type.studio.id,
    data.lidarr_secondary_album_type.mixtape.id,
    data.lidarr_secondary_album_type.soundtrack.id,
  ]
  release_statuses = [
    data.lidarr_release_status.official.id,
  ]
}

resource "lidarr_download_client_qbittorrent" "lidarr" {
  enable         = true
  priority       = 1
  name           = "qBittorrent"
  host           = "qbittorrent.media.svc.cluster.local"
  username       = var.username
  password       = var.password
  use_ssl        = false
  url_base       = "/"
  port           = 8080
  music_category = "lidarr"
  first_and_last = true
}

resource "lidarr_media_management" "lidarr" {
  unmonitor_previous_tracks = true
  hardlinks_copy            = true
  chmod_folder              = "775"
  chown_group               = "568"
  create_empty_folders      = true
  delete_empty_folders      = false
  download_propers_repacks  = "preferAndUpgrade"
  extra_file_extensions     = "srt"
  file_date                 = "albumReleaseDate"
  import_extra_files        = false
  minimum_free_space        = 100000
  recycle_bin_path          = ""
  recycle_bin_days          = 7
  rescan_after_refresh      = "always"
  set_permissions           = true
  skip_free_space_check     = false
  watch_library_for_changes = true
  allow_fingerprinting      = "allFiles"
}

locals {
  track_name = "{Album-TitleThe}-({Release-Year})/{track:00}-{Track-Title}-{MediaInfo-AudioCodec}-{MediaInfo-AudioBitRate}"
}

resource "lidarr_naming" "lidarr" {
  rename_tracks              = true
  replace_illegal_characters = true
  artist_folder_format       = "{Artist-NameThe}"
  multi_disc_track_format    = local.track_name
  standard_track_format      = local.track_name
}

resource "lidarr_root_folder" "lidarr" {
  name                    = "Music"
  path                    = "/impulse/media/Musics"
  monitor_option          = "all"
  quality_profile_id      = resource.lidarr_quality_profile.lossless.id
  metadata_profile_id     = resource.lidarr_metadata_profile.standard.id
  new_item_monitor_option = "all"
}

data "lidarr_quality" "flac-24bit" { name = "FLAC 24bit" }
data "lidarr_quality" "flac" { name = "FLAC" }
data "lidarr_quality" "wavpack" { name = "WavPack" }
data "lidarr_quality" "ape" { name = "APE" }
data "lidarr_quality" "alac" { name = "ALAC" }

data "lidarr_quality" "ogg-vorbis-q10" { name = "OGG Vorbis Q10" }
data "lidarr_quality" "aac-320" { name = "AAC-320" }
data "lidarr_quality" "ogg-vorbis-q9" { name = "OGG Vorbis Q9" }
data "lidarr_quality" "mp3-320" { name = "MP3-320" }
data "lidarr_quality" "aac-vbr" { name = "AAC-VBR" }
data "lidarr_quality" "mp3-vbr-v0" { name = "MP3-VBR-V0" }

data "lidarr_quality" "aac-256" { name = "AAC-256" }
data "lidarr_quality" "ogg-vorbis-q8" { name = "OGG Vorbis Q8" }
data "lidarr_quality" "mp3-256" { name = "MP3-256" }
data "lidarr_quality" "mp3-vbr-v2" { name = "MP3-VBR-V2" }
data "lidarr_quality" "ogg-vorbis-q7" { name = "OGG Vorbis Q7" }

data "lidarr_quality" "mp3-224" { name = "MP3-224" }
data "lidarr_quality" "aac-192" { name = "AAC-192" }
data "lidarr_quality" "wma" { name = "WMA" }
data "lidarr_quality" "ogg-vorbis-q6" { name = "OGG Vorbis Q6" }
data "lidarr_quality" "mp3-192" { name = "MP3-192" }

resource "lidarr_quality_profile" "lossless" {
  name            = "Lossless"
  upgrade_allowed = true
  cutoff          = 1150

  quality_groups = [
    {
      name = "Lossless",
      id   = 1150,
      qualities = [
        data.lidarr_quality.flac-24bit,
        data.lidarr_quality.flac,
        data.lidarr_quality.wavpack,
        data.lidarr_quality.ape,
        data.lidarr_quality.alac,
      ]
    },
    {
      id   = 1100,
      name = "High Quality Lossless",
      qualities = [
        data.lidarr_quality.ogg-vorbis-q10,
        data.lidarr_quality.aac-320,
        data.lidarr_quality.ogg-vorbis-q9,
        data.lidarr_quality.mp3-320,
        data.lidarr_quality.aac-vbr,
        data.lidarr_quality.mp3-vbr-v0,
      ]
    },
    {
      id   = 1050
      name = "Mid Quality Lossless",
      qualities = [
        data.lidarr_quality.aac-256,
        data.lidarr_quality.ogg-vorbis-q8,
        data.lidarr_quality.mp3-256,
        data.lidarr_quality.mp3-vbr-v2,
        data.lidarr_quality.ogg-vorbis-q7,
      ]
    },
    {
      id   = 1000,
      name = "Low Quality Lossless",
      qualities = [
        data.lidarr_quality.mp3-224,
        data.lidarr_quality.aac-192,
        data.lidarr_quality.wma,
        data.lidarr_quality.ogg-vorbis-q6,
        data.lidarr_quality.mp3-192,
      ]
    },
  ]
}

resource "lidarr_host" "lidarr" {
  launch_browser  = false
  port            = 8686
  url_base        = ""
  bind_address    = "*"
  application_url = "https://${var.urls.lidarr}"
  instance_name   = "Lidarr"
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
    folder    = "/var/lib/lidarr/backup"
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

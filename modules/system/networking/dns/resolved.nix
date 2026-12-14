{
  rbn.system._.networking._.dns._.resolved.nixos = { lib, ... }: {
    networking.networkmanager.dns = "systemd-resolved";
    networking.resolvconf.enable = false;

    services.dnsmasq.enable = lib.mkForce false;

    services.resolved = {
      enable = true;

      settings.Resolve = {
        Domains = [
          "lab"
          "~."
        ];
        DNSOverTLS = "opportunistic";
        FallbackDNS = [
          "9.9.9.9"
          "149.112.112.112"
          "2620:fe::fe"
          "2620:fe::9"
        ];
      };
    };
  };
}

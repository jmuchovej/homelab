{
  rbn.system._.networking._.dns._.dnsmasq.nixos =
    {
      host,
      inputs,
      lib,
      ...
    }:
    let
      topology = lib.importTOML "${inputs.self}/topology.toml";
    in
    {
      networking.networkmanager.dns = "none"; # prevent NM from spawning its own `dnsmasq`
      services.resolved.enable = lib.mkForce false;

      services.dnsmasq = {
        enable = true;
        resolveLocalQueries = true;

        settings = {
          strict-order = true;

          # The relay must stay first: it alone answers `lab` and the datacenter
          # zone, and under strict-order an upstream ahead of it would answer
          # those names with an NXDOMAIN that dnsmasq does not fall through on.
          server = [
            topology.networks.${host.datacenter}.lab.gateway
            "9.9.9.9"
            "149.112.112.112"
            "2620:fe::fe"
            "2620:fe::9"
          ];

          interface = [ "lo" ];
        };
      };
    };
}

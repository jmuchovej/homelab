{
  rbn.services._.avahi.nixos = {
    services.avahi = {
      enable = true;

      extraServiceFiles = {
        smb = ''
          <?xml version="1.0" standalone='no'?><!--*-nxml-*-->
          <!DOCTYPE service-group SYSTEM "avahi-service.dtd">
          <service-group>
            <name replace-wildcards="yes">%h</name>
            <service>
              <type>_smb._tcp</type>
              <port>445</port>
            </service>
          </service-group>
        '';
      };

      # resolve .local domains
      nssmdns4 = true;

      # pass avahi port(s) to the firewall
      openFirewall = true;

      settings.publish = {
        publish-domain = true;
        publish-hinfo = true;
        publish-addresses = true;
        publish-workstation = true;
        disable-publishing = false;
        disable-user-service-publishing = false;
      };
    };
  };
}

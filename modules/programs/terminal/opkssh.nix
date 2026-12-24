{
  rbn.programs._.terminal._.opkssh.hm = { pkgs, ... }: {
    home.packages = [ pkgs.opkssh ];

    home.file.".opk/config.yml".text = ''
      default_provider: authentik

      providers:
        - alias: authentik
          issuer: https://id.jm0.io/application/o/opkssh-oauth/
          client_id: opkssh
          scopes: openid profile email groups
          redirect_uris:
            - http://localhost:3000/login-callback
            - http://localhost:10001/login-callback
            - http://localhost:11110/login-callback
    '';
  };
}

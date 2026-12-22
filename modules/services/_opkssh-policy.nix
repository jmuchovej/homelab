{
  lib,
  writeShellApplication,
  coreutils,
  jq,
  issuer,
  client-id,
  groups,
  local-users,
}:
writeShellApplication {
  name = "opkssh-policy";

  runtimeInputs = [
    coreutils
    jq
  ];

  # opkssh ORs every policy source: whatever this prints as `allow` is final.
  text = ''
    deny() {
      echo deny
      exit 1
    }

    principal="''${OPKSSH_PLUGIN_U:-}"

    [ -n "$principal" ] || deny
    [ "''${OPKSSH_PLUGIN_ISS:-}" = ${lib.escapeShellArg issuer} ] || deny
    [ "''${OPKSSH_PLUGIN_AUD:-}" = ${lib.escapeShellArg client-id} ] || deny
    [ "''${OPKSSH_PLUGIN_SUB:-}" = "$principal" ] || deny

    local_users=(${lib.escapeShellArgs local-users})
    for name in "''${local_users[@]}"; do
      [ "$principal" != "$name" ] || deny
    done

    uid="$(id -u -- "$principal" 2>/dev/null)" || deny
    [ "$uid" -ge 1000 ] || deny

    jq -en --argjson allowed ${lib.escapeShellArg (builtins.toJSON groups)} \
      '(env.OPKSSH_PLUGIN_GROUPS | fromjson) as $have | any($have[]; IN($allowed[]))' \
      >/dev/null 2>&1 || deny

    echo allow
  '';
}

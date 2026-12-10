# kubeconform changed manifests against the k8s-schemas catalog (same one
# .zed/settings.json maps for the editor). Catches wrong/unknown fields at
# commit time — BEFORE a push turns them into a stalled dependency wave.
{ pkgs, ... }:
pkgs.writeShellApplication {
  name = "check-k8s-schemas";
  runtimeInputs = with pkgs; [
    fluxcd
    kubeconform
  ];
  text = ''
    # dummies for cluster-side postBuild substitution — shaped to satisfy the
    # schemas (hostname/CIDR/quantity patterns). `envsubst --strict` makes
    # any variable missing from this list a loud failure, not a silent
    # pass-through.
    export DATACENTER=dc
    export DC_DOMAIN=dc.example.com
    export DOMAIN=example.com
    export ADMIN_CIDR=10.0.0.0/16
    export LAB_CIDR=10.0.0.0/16
    export LAB_GATEWAY=10.0.0.1
    export LAB_PREFIX=10.0
    export LB_POOL_CIDR=10.0.1.0/24
    export LB_PREFIX=10.0.1
    export AK_OUTPOST_PROXY=ak-outpost-proxy
    export APP=app
    export DB_SIZE=1Gi
    export HOST=10.0.0.1
    export MK_SUFFIX=1
    export MT_SUFFIX=01
    export DB_LB_IP=10.0.0.2
    export DB_LB_OCTET=2
    export GH_OWNER=owner
    export GH_REPO=repo
    export RUNNER_MAX=1
    export RUNNER_NAME=runner
    export ST_KEY=aaaa-bbbb
    export ST_NODE=node
    export ST_DB_SIZE=1Gi
    export ST_MEM_LIMIT=1Gi
    export ST_LB_IP=10.0.0.3
    export ST_LB_OCTET=3

    cache="''${XDG_CACHE_HOME:-$HOME/.cache}/kubeconform"
    mkdir -p "$cache"

    fail=0
    for f in "$@"; do
      if ! flux envsubst --strict <"$f" |
        kubeconform -strict -skip Secret \
          -cache "$cache" \
          -schema-location default \
          -schema-location 'https://k8s-schemas.home-operations.com/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json' \
          -ignore-missing-schemas; then
        echo "✗ $f"
        fail=1
      fi
    done
    exit "$fail"
  '';
}

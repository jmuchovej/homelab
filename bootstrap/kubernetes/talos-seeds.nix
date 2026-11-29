# `lib` must carry `lib.rbn` (render-yaml); pkgs.lib does not.
{
  lib,
  pkgs,
  cluster,
}:
let
  charts = lib.importJSON ./charts.json;

  fetch-oci =
    name: c:
    pkgs.runCommand "${name}-${c.version}.tgz"
      {
        nativeBuildInputs = [ pkgs.kubernetes-helm ];
        outputHashMode = "flat";
        outputHash = c.hash;
        SSL_CERT_FILE = "${pkgs.cacert}/etc/ssl/certs/ca-bundle.crt";
      }
      ''
        export HOME="$TMPDIR"
        mkdir "$TMPDIR/chart"
        helm pull ${c.oci} --version ${c.version} --destination "$TMPDIR/chart"
        cp "$TMPDIR"/chart/*.tgz "$out"
      '';

  fetch = name: c: if c ? oci then fetch-oci name c else pkgs.fetchurl { inherit (c) url hash; };

  schemas = pkgs.linkFarm "talos-seed-schemas" [
    {
      name = "fluxcd.controlplane.io/fluxinstance_v1.json";
      path = ./schemas/fluxinstance_v1.json;
    }
    {
      name = "namespace-v1.json";
      path = ./schemas/namespace-v1.json;
    }
    {
      name = "secret-v1.json";
      path = ./schemas/secret-v1.json;
    }
  ];

  flux-instance = pkgs.writeText "flux-instance.yaml" (
    lib.rbn.render-yaml ./flux-instance.yaml { dc-domain = cluster; }
  );
in
pkgs.runCommand "talos-seeds-${cluster}"
  {
    nativeBuildInputs = with pkgs; [
      kubernetes-helm
      kubeconform
      yq-go
    ];
  }
  ''
    pin() {
      local want
      want=$(yq 'select(.kind == "HelmChart") | .spec.version' "$2")
      if [ "$want" != "$3" ]; then
        echo "$1 pins $want but charts.json records $3 —" \
          "run 'just bootstrap k8s update-charts'" >&2
        exit 1
      fi
    }
    pin cilium.yaml ${./cilium.yaml} ${charts.cilium.version}
    pin flux-operator.yaml ${./flux-operator.yaml} ${charts.flux-operator.version}

    export HOME="$TMPDIR"
    mkdir "$out"

    helm template cilium ${fetch "cilium" charts.cilium} \
      --namespace kube-system \
      --values ${./cilium-values.yaml} \
      --values ${./cilium-values.talos.yaml} \
      > "$out/cilium.yaml"

    # helm's --create-namespace is an install flag; a render has to carry it
    {
      printf 'apiVersion: v1\nkind: Namespace\nmetadata:\n  name: flux-system\n---\n'
      helm template flux-operator ${fetch "flux-operator" charts.flux-operator} \
        --namespace flux-system \
        --include-crds
    } > "$out/flux-operator.yaml"

    cp ${flux-instance} "$out/flux-instance.yaml"

    kubeconform -strict -ignore-missing-schemas \
      -schema-location '${schemas}/{{.Group}}/{{.ResourceKind}}_{{.ResourceAPIVersion}}.json' \
      -schema-location '${schemas}/{{.ResourceKind}}{{.KindSuffix}}.json' \
      -summary \
      "$out"/*.yaml
  ''

{
  pkgs,
  name,
  cluster,
  endpoint,
  talos-version,
  kubernetes-version,
  patches,
}:
pkgs.runCommand "check-talos-machineconfig-${name}"
  {
    nativeBuildInputs = with pkgs; [
      talosctl
      yq-go
    ];
  }
  ''
    cd "$TMPDIR"
    talosctl gen secrets --output-file secrets.yaml
    talosctl gen config ${cluster} ${endpoint} \
      --with-secrets secrets.yaml \
      ${pkgs.lib.concatMapStringsSep " " (p: "--config-patch @${p}") patches} \
      --output-types controlplane \
      --talos-version ${talos-version} \
      --kubernetes-version ${kubernetes-version} \
      --with-docs=false \
      --with-examples=false \
      --output controlplane.yaml
    talosctl validate --config controlplane.yaml --mode cloud

    # validate does not check Kubernetes against the Talos release; the node does
    kubelet=$(yq 'select(has("machine")) | .machine.kubelet.image' controlplane.yaml)
    if [ "''${kubelet##*:v}" != "${kubernetes-version}" ]; then
      echo "generated kubelet $kubelet, expected Kubernetes ${kubernetes-version} from image.json" >&2
      exit 1
    fi

    # nocloud meta-data does not set the hostname; the config must
    hostname=$(yq 'select(.kind == "HostnameConfig") | .hostname' controlplane.yaml)
    if [ "$hostname" != "${name}" ]; then
      echo "generated HostnameConfig hostname '$hostname', expected ${name}" >&2
      exit 1
    fi
    touch "$out"
  ''

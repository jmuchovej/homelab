{
  inputs,
  lib,
  __findFile,
  ...
}:
let
  machineconfig = inputs.self + "/bootstrap/talos/machineconfig.yaml";
  image = lib.importJSON (inputs.self + "/bootstrap/talos/image.json");
  seed-tree = inputs.self + "/bootstrap/kubernetes";

  installer-pin =
    let
      m = builtins.match ".*ghcr.io/siderolabs/installer:(v([0-9]+\\.[0-9]+)\\.[0-9]+).*" (
        builtins.readFile machineconfig
      );
    in
    if m == null then
      throw "talos: no ghcr.io/siderolabs/installer pin in bootstrap/talos/machineconfig.yaml"
    else
      {
        version = builtins.elemAt m 0;
        minor = builtins.elemAt m 1;
      };
in
{
  flake-file.inputs.nixvirt.url = "github:AshleyYakeley/NixVirt";

  den.schema.host =
    { lib, ... }:
    let
      inherit (lib) mkOption;
      inherit (lib.types)
        attrsOf
        ints
        str
        submodule
        ;
    in
    {
      options.talos.guests = mkOption {
        default = { };
        description = "Talos guest clusters this hypervisor runs, keyed by cluster domain.";
        type = attrsOf (
          submodule (
            { name, ... }:
            {
              options = {
                address = mkOption {
                  type = str;
                  description = "The guest's static address on its VLAN; the apiserver endpoint is `https://<address>:6443`.";
                };
                vlan = mkOption {
                  type = str;
                  description = "Name of a `topology.toml` VLAN marked `isolated`.";
                };
                vcpus = mkOption {
                  type = ints.positive;
                  default = 4;
                };
                memory = mkOption {
                  type = ints.positive;
                  default = 8;
                  description = "GiB.";
                };
                disk-size = mkOption {
                  type = ints.positive;
                  default = 64;
                  description = "GiB. The guest's dataset reserves this plus one GiB.";
                };
                name = mkOption {
                  type = str;
                  default = "talos-${builtins.replaceStrings [ "." ] [ "-" ] name}";
                  description = "Domain name and hostname.";
                };
              };
            }
          )
        );
      };
    };

  rbn.system._.virtualization._.talos = {
    includes = [ <rbn/system/virtualization/libvirt> ];

    nixos =
      {
        config,
        lib,
        pkgs,
        host,
        ...
      }:
      let
        inherit (lib)
          mapAttrsToList
          mkIf
          mkMerge
          getExe
          ;
        inherit (lib.rbn)
          mk-uuid
          mk-vm-mac
          render-yaml
          get-secret'
          ;

        nixvirt = inputs.nixvirt.lib;
        topology = lib.importTOML (inputs.self + "/topology.toml");
        guests = host.talos.guests;
        inherit (host.virtualization) uplink images-dataset;

        talosctl = getExe pkgs.talosctl;
        virsh = "${pkgs.libvirt}/bin/virsh --connect qemu:///system";
        talos-version = "v${installer-pin.minor}";

        is-isolated = g: topology.vlans.${g.vlan}.isolated or false;
        is-placeable = g: uplink != null && is-isolated g;

        nocloud-image =
          if image.version != installer-pin.version then
            throw "talos: image.json records ${image.version} but machineconfig.yaml pins ${installer-pin.version} — run 'just bootstrap talos update-image'"
          else
            pkgs.fetchurl { inherit (image) url hash; };

        mk-guest =
          cluster: g:
          let
            inherit (g) name address;
            vlan = topology.vlans.${g.vlan};
            vlan-dev = "${uplink}.${toString vlan.vlan_id}";
            endpoint = "https://${address}:6443";
            mac = mk-vm-mac name;

            state = "/var/lib/talos/${name}";
            dataset = "${images-dataset}/${name}";
            disk = "/${dataset}/disk.qcow2";
            drive = "/${dataset}/config.iso";
            reserve = "${toString (g.disk-size + 1)}G";

            bundle = "kubernetes/talos/${cluster}/secrets";
            age-key = "kubernetes/flux/${cluster}/age-key";
            agekey-template = "talos-${name}-flux-agekey.yaml";
            agekey-path = config.sops.templates.${agekey-template}.path;

            base = pkgs.writeText "${name}-machineconfig.yaml" (
              render-yaml machineconfig {
                inherit
                  cluster
                  endpoint
                  mac
                  address
                  ;
                inherit (vlan) gateway;
                prefix = lib.last (lib.splitString "/" vlan.cidr);
              }
            );

            # gen config emits `HostnameConfig { auto: stable }`, which cannot
            # carry a hostname too; replace the document, in this order
            hostname-patches = [
              (pkgs.writeText "${name}-hostname-delete.yaml" (
                builtins.toJSON {
                  apiVersion = "v1alpha1";
                  kind = "HostnameConfig";
                  "$patch" = "delete";
                }
              ))
              (pkgs.writeText "${name}-hostname.yaml" (
                builtins.toJSON {
                  apiVersion = "v1alpha1";
                  kind = "HostnameConfig";
                  hostname = name;
                }
              ))
            ];

            seeds = import (seed-tree + "/talos-seeds.nix") { inherit lib pkgs cluster; };

            # never add the age key here: this is a store path
            inline-manifests =
              pkgs.runCommand "${name}-inline-manifests.yaml"
                {
                  nativeBuildInputs = [ pkgs.yq-go ];
                }
                ''
                  yq -n '.cluster.inlineManifests = [
                    {"name": "cilium", "contents": load_str("${seeds}/cilium.yaml")},
                    {"name": "flux-operator", "contents": load_str("${seeds}/flux-operator.yaml")},
                    {"name": "flux-instance", "contents": load_str("${seeds}/flux-instance.yaml")}
                  ]' > "$out"
                '';

            gen-config-flags = [
              "--talos-version ${talos-version}"
              "--kubernetes-version ${image.kubernetes}"
              "--with-docs=false"
              "--with-examples=false"
            ];

            domain = {
              type = "kvm";
              inherit name;
              uuid = mk-uuid "domain-${name}";
              vcpu = {
                placement = "static";
                count = g.vcpus;
              };
              memory = {
                count = g.memory;
                unit = "GiB";
              };
              os = {
                type = "hvm";
                arch = "x86_64";
                machine = "q35";
                boot = [ { dev = "hd"; } ];
              };
              features = {
                acpi = { };
                apic = { };
              };
              cpu.mode = "host-passthrough";
              clock.offset = "utc";
              devices = {
                emulator = "${config.virtualisation.libvirtd.qemu.package}/bin/qemu-system-x86_64";
                disk = [
                  {
                    type = "file";
                    device = "disk";
                    driver = {
                      name = "qemu";
                      type = "qcow2";
                      discard = "unmap";
                    };
                    source.file = disk;
                    target = {
                      dev = "vda";
                      bus = "virtio";
                    };
                  }
                  {
                    type = "file";
                    device = "cdrom";
                    driver = {
                      name = "qemu";
                      type = "raw";
                    };
                    source.file = drive;
                    target = {
                      dev = "sda";
                      bus = "sata";
                    };
                    readonly = true;
                  }
                ];
                interface = {
                  type = "direct";
                  source = {
                    dev = vlan-dev;
                    mode = "bridge";
                  };
                  mac.address = mac;
                  model.type = "virtio";
                };
                serial = {
                  type = "pty";
                  target.port = 0;
                };
                console = {
                  type = "pty";
                  target = {
                    type = "serial";
                    port = 0;
                  };
                };
                rng = {
                  model = "virtio";
                  backend = {
                    model = "random";
                    source = "/dev/urandom";
                  };
                };
                # libvirt adds both unless told not to
                controller = [
                  {
                    type = "usb";
                    model = "none";
                  }
                ];
                memballoon.model = "none";
              };
            };

            talos-path = [
              pkgs.talosctl
              pkgs.kubectl
            ];
          in
          # a guest that fails an assertion below contributes nothing, so the
          # assertion is what reports instead of an option-type error
          mkIf (is-placeable g) (mkMerge [
            (get-secret' bundle)
            (get-secret' age-key)
            {
              sops.secrets.${bundle} = {
                mode = "0400";
                owner = "root";
              };

              sops.templates.${agekey-template}.content = render-yaml (seed-tree + "/flux-agekey.yaml") {
                agekey = config.sops.placeholder.${age-key};
              };

              networking.vlans.${vlan-dev} = {
                id = vlan.vlan_id;
                interface = uplink;
              };
              networking.networkmanager.unmanaged = [ "interface-name:${vlan-dev}" ];
              # its script deletes and recreates the device, which destroys the
              # running guest's macvtap; a changed unit waits for the next boot
              systemd.services."${vlan-dev}-netdev".restartIfChanged = false;

              virtualisation.libvirt.connections."qemu:///system".domains = [
                {
                  definition = nixvirt.domain.writeXML domain;
                  # never let nixvirt.service power the guest off; a changed
                  # definition takes effect on the guest's next restart
                  active = null;
                  restart = false;
                }
              ];

              system.checks = [
                (import (inputs.self + "/bootstrap/talos/checks.nix") {
                  inherit
                    pkgs
                    name
                    cluster
                    endpoint
                    talos-version
                    ;
                  kubernetes-version = image.kubernetes;
                  patches = [ base ] ++ hostname-patches ++ [ inline-manifests ];
                })
              ];

              systemd.services."talos-seed-${name}" = {
                description = "Provision the ${cluster} Talos guest's disk and config drive, and start it";
                # libvirtd is socket-activated and idles out; Wants, not
                # Requires, so its exit does not stop this unit
                after = [
                  "libvirtd.service"
                  "nixvirt.service"
                  "zfs-mount.service"
                  "${vlan-dev}-netdev.service"
                ];
                wants = [
                  "libvirtd.service"
                  "nixvirt.service"
                  "${vlan-dev}-netdev.service"
                ];
                wantedBy = [ "multi-user.target" ];
                path = [
                  pkgs.talosctl
                  pkgs.cdrkit
                  pkgs.qemu-utils
                  pkgs.xz
                  pkgs.yq-go
                  config.boot.zfs.package
                ];
                serviceConfig = {
                  Type = "oneshot";
                  RemainAfterExit = true;
                };
                script = ''
                  set -euo pipefail
                  umask 077

                  zfs list -H -o name ${images-dataset} >/dev/null 2>&1 || zfs create -p ${images-dataset}
                  if ! zfs list -H -o name ${dataset} >/dev/null 2>&1; then
                    zfs create -o refreservation=${reserve} -o refquota=${reserve} ${dataset}
                  fi
                  zfs set refreservation=${reserve} refquota=${reserve} ${dataset}

                  mount=$(zfs get -H -o value mountpoint ${dataset})
                  if [ "$mount" != /${dataset} ] || [ "$(zfs get -H -o value mounted ${dataset})" != yes ]; then
                    echo "${dataset} must be mounted at /${dataset} (mountpoint: $mount)" >&2
                    exit 1
                  fi
                  chmod 0711 /${dataset}

                  if [ ! -e ${disk} ]; then
                    xz -dc ${nocloud-image} > /${dataset}/disk.raw.tmp
                    qemu-img convert -f raw -O qcow2 /${dataset}/disk.raw.tmp /${dataset}/disk.qcow2.tmp
                    rm /${dataset}/disk.raw.tmp
                    qemu-img resize /${dataset}/disk.qcow2.tmp ${toString g.disk-size}G
                    mv /${dataset}/disk.qcow2.tmp ${disk}
                  fi

                  install -d -m 0700 ${state}
                  work=$(mktemp -d)
                  trap 'rm -rf "$work"' EXIT

                  AGEKEY=${agekey-path} yq \
                    '.cluster.inlineManifests += [{"name": "flux-agekey", "contents": load_str(strenv(AGEKEY))}]' \
                    ${inline-manifests} > "$work/inline-manifests.yaml"

                  ${talosctl} gen config ${cluster} ${endpoint} \
                    --with-secrets ${config.sops.secrets.${bundle}.path} \
                    --config-patch @${base} \
                    ${lib.concatMapStringsSep " " (p: "--config-patch @${p}") hostname-patches} \
                    --config-patch @"$work/inline-manifests.yaml" \
                    --output-types controlplane,talosconfig \
                    ${lib.concatStringsSep " " gen-config-flags} \
                    --output "$work/gen" \
                    --force
                  install -m 0400 "$work/gen/controlplane.yaml" ${state}/controlplane.yaml
                  install -m 0400 "$work/gen/talosconfig" ${state}/talosconfig

                  # nocloud wants the volume label `cidata` and exactly these names
                  cp ${state}/controlplane.yaml "$work/user-data"
                  printf 'instance-id: %s\nlocal-hostname: %s\n' ${name} ${name} > "$work/meta-data"
                  genisoimage -quiet -output /${dataset}/config.iso.tmp \
                    -volid cidata -joliet -rock "$work/user-data" "$work/meta-data"
                  chmod 0400 /${dataset}/config.iso.tmp
                  mv /${dataset}/config.iso.tmp ${drive}

                  # tolerate another starter winning the race
                  if [ "$(${virsh} domstate ${name} || true)" != running ]; then
                    ${virsh} start ${name} || [ "$(${virsh} domstate ${name})" = running ]
                  fi
                '';
              };

              systemd.services."talos-bootstrap-${name}" = {
                description = "Bootstrap etcd on the ${cluster} Talos guest (once)";
                after = [ "talos-seed-${name}.service" ];
                wants = [ "talos-seed-${name}.service" ];
                wantedBy = [ "multi-user.target" ];
                path = talos-path;
                # simple, not oneshot: activation must never wait for the guest
                serviceConfig = {
                  Type = "simple";
                  RemainAfterExit = true;
                };
                script = ''
                  set -uo pipefail
                  until out=$(${talosctl} --talosconfig ${state}/talosconfig -e ${address} -n ${address} bootstrap 2>&1) \
                    || [[ "$out" == *AlreadyExists* ]]; do
                    echo "waiting for apid on ${address}: $out"
                    sleep 5
                  done
                  echo "bootstrapped (or already was): $out"
                '';
              };

              systemd.services."talos-apply-${name}" = {
                description = "Apply the ${cluster} Talos guest's machine config and seed manifests";
                after = [
                  "talos-seed-${name}.service"
                  "talos-bootstrap-${name}.service"
                ];
                wants = [ "talos-bootstrap-${name}.service" ];
                wantedBy = [ "multi-user.target" ];
                path = talos-path;
                restartTriggers = [
                  base
                ]
                ++ hostname-patches
                ++ [
                  "${seed-tree}/cilium-values.talos.yaml"
                  seeds
                  config.sops.templates.${agekey-template}.content
                ];
                # simple, not oneshot: activation must never wait for the guest;
                # it may run alongside bootstrap, since it waits for readyz itself
                serviceConfig = {
                  Type = "simple";
                  RemainAfterExit = true;
                };
                script = ''
                  set -euo pipefail
                  umask 077
                  talos() { ${talosctl} --talosconfig ${state}/talosconfig -e ${address} -n ${address} "$@"; }

                  until talos version >/dev/null 2>&1; do sleep 5; done
                  talos apply-config --file ${state}/controlplane.yaml

                  talos kubeconfig --force --merge=false ${state}/kubeconfig
                  export KUBECONFIG=${state}/kubeconfig
                  until kubectl get --raw /readyz >/dev/null 2>&1; do sleep 5; done

                  # CRDs from the operator chart must be established before the FluxInstance applies
                  until kubectl apply --server-side --force-conflicts \
                    -f ${seeds}/cilium.yaml \
                    -f ${seeds}/flux-operator.yaml \
                    -f ${seeds}/flux-instance.yaml \
                    -f ${agekey-path}; do
                    sleep 10
                  done
                '';
              };
            }
          ]);
      in
      mkMerge (
        [
          {
            assertions = [
              {
                assertion = guests == { } || uplink != null;
                message = "talos: host.virtualization.uplink must be set when talos.guests is non-empty";
              }
            ]
            ++ mapAttrsToList (cluster: g: {
              assertion = topology.vlans ? ${g.vlan};
              message = "talos guest ${cluster}: VLAN '${g.vlan}' is not in topology.toml";
            }) guests
            ++ mapAttrsToList (cluster: g: {
              assertion = !(topology.vlans ? ${g.vlan}) || is-isolated g;
              message = "talos guest ${cluster}: VLAN '${g.vlan}' is not marked `isolated` in topology.toml";
            }) guests;
          }
          (mkIf (guests != { }) { environment.systemPackages = [ pkgs.talosctl ]; })
        ]
        ++ mapAttrsToList mk-guest guests
      );
  };
}

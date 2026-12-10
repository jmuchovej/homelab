# Network Quick Reference - Dantooine (da)

## Router Information

**Device**: MikroTik hAP ax³\
**Hostname**: relay01\
**Management IP**: 10.42.0.1\
**WAN Interface**: ether1 (DHCP from ISP)

## Network Topology

```
Internet
   ↓
[relay01] ← hAP ax³ (10.42.0.1)
   ├─ ether2 → VLAN 42 (Management)
   ├─ ether3 → VLAN 69 (Homelab) → da-vcx-1
   ├─ ether4 → VLAN 69 (Homelab) → da-vcx-2
   ├─ ether5 → [relay02] L009UiGS-RM (Trunk)
   ├─ wifi1  → 5GHz "Holonet"
   └─ wifi2  → VLAN 66 (IoT) 2.4GHz "The Droids You're Looking For"
```

## VLANs

| VLAN  | ID  | Network      | Gateway   | DHCP Range         | Description |
| ----- | --- | ------------ | --------- | ------------------ | ----------- |
| vlan1 | 42  | 10.42.0.0/24 | 10.42.0.1 | 10.42.0.20-254     | Management  |
| vlan2 | 69  | 10.69.0.0/16 | 10.69.0.1 | 10.69.0.20-255.254 | Homelab     |
| vlan3 | 99  | 10.99.0.0/16 | 10.99.0.1 | 10.99.0.20-255.254 | Trusted     |
| vlan4 | 94  | 10.94.0.0/16 | 10.94.0.1 | 10.94.0.20-255.254 | Guest       |
| vlan5 | 66  | 10.66.0.0/16 | 10.66.0.1 | 10.66.0.20-255.254 | IoT         |

### Additional Homelab Addressing

| Subnet       | Purpose                  |
| ------------ | ------------------------ |
| 10.42.1.0/24 | K3s Management (Homelab) |
| 10.69.1.1    | VIP for Consul/Traefik   |

## WiFi Networks

| SSID                          | Radio | Band   | Security      | VLAN | Password                                |
| ----------------------------- | ----- | ------ | ------------- | ---- | --------------------------------------- |
| Holonet                       | wifi1 | 5GHz   | WPA2/WPA3-PSK | N/A  | ions-audibly-topeka-foam-kidnap-caveman |
| The Droids You're Looking For | wifi2 | 2.4GHz | Open          | 66   | (none)                                  |

### WiFi Technical Details

**wifi1 (5GHz):**

- Band: 802.11ax (WiFi 6)
- Channels: 5170-5330, 5490-5730, 5735-5835 MHz
- Width: 20/40/80 MHz
- Features: 802.11r Fast Transition enabled

**wifi2 (2.4GHz):**

- Band: 802.11ax (WiFi 6)
- Channels: Auto
- Width: 20/40 MHz
- Features: Open network for IoT devices

## Port Assignments

### relay01 (hAP ax³)

| Port   | VLAN | Untagged | Description         |
| ------ | ---- | -------- | ------------------- |
| ether1 | N/A  | WAN      | Internet connection |
| ether2 | 42   | Yes      | Management VLAN     |
| ether3 | 69   | Yes      | Homelab (da-vcx-1)  |
| ether4 | 69   | Yes      | Homelab (da-vcx-2)  |
| ether5 | All  | No       | Trunk to relay02    |
| wifi1  | N/A  | N/A      | 5GHz wireless       |
| wifi2  | 66   | Yes      | IoT WiFi            |

## Static IP Assignments

### Infrastructure

| Device  | Hostname     | IP Address | VLAN | MAC Address       |
| ------- | ------------ | ---------- | ---- | ----------------- |
| relay01 | relay01.mgmt | 10.42.0.1  | 42   | F4:1E:57:0B:F8:1E |
| relay02 | relay02.mgmt | 10.42.0.2  | 42   | D4:01:C3:29:A3:C0 |

### Servers (Homelab VLAN)

| Device   | Hostname     | IP Address | MAC Address       | Notes      |
| -------- | ------------ | ---------- | ----------------- | ---------- |
| da-vcx-1 | da-vcx-1.lab | 10.69.11.0 | 7C:10:C9:46:35:4F | K3s Leader |
| da-vcx-2 | da-vcx-2.lab | 10.69.0.12 | TBD               | K3s Node   |
| da-vcx-3 | da-vcx-3.lab | 10.69.0.13 | TBD               | K3s Node   |
| Hubitat  | hubitat.lab  | 10.69.4.2  | 34:E1:D1:82:00:0F | Home Hub   |

### Services

| Service        | IP/VIP     | Description           |
| -------------- | ---------- | --------------------- |
| Consul/Traefik | 10.69.1.1  | High-availability VIP |
| Home Assistant | 10.69.11.0 | (on da-vcx-1)         |

## Access Methods

### Web Interface (HTTPS)

```
https://10.42.0.1
https://relay01.mgmt
```

**Certificate**: Wildcard cert for \*.da.jm0.io\
**Login**: admin / (SSH key required)

### SSH

```bash
ssh admin@10.42.0.1
ssh admin@relay01.mgmt
```

**Authentication**: SSH key only (password login disabled)\
**Port**: 22

### User Accounts

| User      | Group     | Purpose                                     |
| --------- | --------- | ------------------------------------------- |
| admin     | full      | Administrative access                       |
| terraform | terraform | Infrastructure as Code (Terraform/OpenTofu) |

## DNS Configuration

### Upstream DNS

- Primary: 9.9.9.9 (Quad9)
- Secondary: 149.112.112.112 (Quad9)

### Static DNS Entries

| Name               | Type | Value      | Notes                   |
| ------------------ | ---- | ---------- | ----------------------- |
| router.lan         | A    | 10.42.0.1  | Router alias            |
| relay01.mgmt       | A    | 10.42.0.1  | Management network      |
| relay02.mgmt       | A    | 10.42.0.2  | Management network      |
| \*.da.jm0.io       | A    | 10.69.1.1  | Datacenter services VIP |
| hubitat.da.jm0.io  | A    | 10.69.4.2  | Hubitat hub             |
| da-vcx-1.lab       | A    | 10.69.11.0 | K3s node 1              |
| da-vcx-2.lab       | A    | 10.69.0.12 | K3s node 2              |
| da-vcx-3.lab       | A    | 10.69.0.13 | K3s node 3              |
| home-assistant.lab | A    | 10.69.11.0 | Home Assistant          |
| hubitat.lab        | A    | 10.69.4.2  | Hubitat hub             |

## Firewall Rules Summary

### Inter-VLAN Access

| Source           | Destination     | Service        | Port  | Action |
| ---------------- | --------------- | -------------- | ----- | ------ |
| All VLANs        | WAN             | All            | All   | Allow  |
| All VLANs        | Router          | DNS            | 53    | Allow  |
| Management       | Homelab VIP     | DNS            | 53    | Allow  |
| Guest (10.94/16) | Homelab (10.69) | Plex           | 32400 | Allow  |
| Guest (10.94/16) | Homelab (10.69) | Home Assistant | 8123  | Allow  |
| Management       | Homelab (10.69) | Home Assistant | 8123  | Allow  |
| WAN              | All VLANs       | All            | All   | Drop   |

### Default Policy

- **INPUT**: Drop all from WAN, accept from LAN
- **FORWARD**: Drop invalid, fasttrack established
- **NAT**: Masquerade all outbound traffic

## Kubernetes (K3s) Information

### Network Ranges

| Network         | CIDR          | Purpose          |
| --------------- | ------------- | ---------------- |
| Pod Network     | 10.69.0.0/16  | K3s pod CIDR     |
| Service Network | 10.70.0.0/16  | K3s service CIDR |
| LoadBalancer    | 10.42.1.48-55 | External LB pool |

### BGP Configuration

- **ASN**: 64512 (shared between MikroTik and Cilium)
- **Peers**: MikroTik ↔ Cilium on each node
- **Purpose**: Direct routing for K8s LoadBalancer IPs

## Troubleshooting

### Can't Access Router

1. Check physical connection to ether2 (Management VLAN)
2. Verify IP: Should be in 10.42.0.0/24 range
3. Try static IP: 10.42.0.50/24, gateway 10.42.0.1
4. Reset button: Hold 5s for safe mode, 10s for full reset

### WiFi Issues

**5GHz not visible:**

- Check if channel is on illegal frequency (should avoid 5885 MHz)
- Verify frequency range: 5170-5330, 5490-5730, 5735-5835

**2.4GHz (IoT) not working:**

- Check bridge port status: `/interface bridge port print where interface=wifi2`
- Should NOT be INACTIVE when devices try to connect
- Verify VLAN 66 includes wifi2 as untagged

### View Logs

```routers
/log print
/log print where topics~"wireless"
/log print where topics~"firewall"
```

### Check Active Connections

```routers
/ip firewall connection print
/interface wifi registration-table print
/ip dhcp-server lease print
```

## Configuration Files Location

All configuration scripts are in: `Homelab/mikrotik/`

- `bootstrap-complete.rsc` - Full bootstrap script
- `01-vlan-restoration.hAP-ax³.rsc` - VLAN configuration
- `02-service-firewalls.rsc` - Firewall rules
- `03-dns.rsc` - DNS configuration
- `00.3-remove-defaults.rsc` - Remove default config

## Important Notes

- **192.168.88.0/24 network is removed** - only VLAN networks are active
- **SSH password login disabled** - key-based authentication only
- **VLAN filtering enabled** - all traffic must be on proper VLANs
- **DFS channels in use** - 5GHz may have radar detection delays

---

**Last Updated**: January 2026\
**Network**: Dantooine (da)\
**Documentation**: See `mikrotik/BOOTSTRAP-GUIDE.md` for setup instructions

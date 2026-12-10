# MikroTik Bootstrap Guide

Complete guide for resetting and configuring your MikroTik hAP ax³ (relay01) from scratch.

## Overview

This bootstrap process will:

1. Reset the router to factory defaults (no default config)
2. Configure management access on VLAN 42 (10.42.0.0/24)
3. Set up all VLANs (Management, Homelab, Trusted, Guest, IoT)
4. Configure firewall rules and DNS
5. Set up WiFi networks (5GHz and 2.4GHz)
6. Install datacenter SSL certificates
7. Configure SSH key authentication
8. Remove the default 192.168.88.0/24 network

## Prerequisites

### 1. Files to Upload

You'll need to upload these files to the router **before** resetting:

**Scripts:**

- `bootstrap-complete.rsc` - Main bootstrap script
- `01-vlan-restoration.hAP-ax³.rsc` - VLAN configuration
- `00.3-remove-defaults.rsc` - Remove default 192.168.88.0/24 config
- `02-service-firewalls.rsc` - Firewall rules
- `03-dns.rsc` - DNS configuration

**Certificates:** (from `secrets/certificates/da/`)

- `ca.crt` - Datacenter CA certificate
- `wildcard.crt` - Wildcard certificate for \*.da.jm0.io
- `wildcard.key` - Private key for wildcard certificate

**SSH Key:**

- `admin@mikrotik.pub` - Your SSH public key

### 2. Required Equipment

- Computer connected to the router (ideally on ether2 for management VLAN)
- Network cable
- Router at factory settings or ready to be reset

### 3. Network Setup

During bootstrap, the router will temporarily use:

- **IP**: 10.42.0.1/24 on ether2
- **Your computer should be**: 10.42.0.x/24 (DHCP will be available after VLAN config)

## Step-by-Step Instructions

### Step 1: Access Current Router

Connect to your router (if not already reset):

```bash
# Via WebUI
open https://relay01.mgmt

# Via SSH
ssh admin@relay01.mgmt
```

### Step 2: Upload Files

Upload all required files to the router:

```bash
# From your Homelab directory
cd mikrotik

# Upload scripts
scp bootstrap-complete.rsc admin@relay01.mgmt:/
scp 01-vlan-restoration.hAP-ax³.rsc admin@relay01.mgmt:/
scp 00.3-remove-defaults.rsc admin@relay01.mgmt:/
scp 02-service-firewalls.rsc admin@relay01.mgmt:/
scp 03-dns.rsc admin@relay01.mgmt:/

# Upload certificates
cd ../secrets/certificates/da
scp ca.crt admin@relay01.mgmt:/
scp wildcard.crt admin@relay01.mgmt:/
scp wildcard.key admin@relay01.mgmt:/

# Upload SSH public key
cd ~/
scp ~/.ssh/admin@mikrotik.pub admin@relay01.mgmt:/
```

**Alternative: Use WinBox/WebUI File Upload**

If SSH isn't available yet, use the WebUI:

1. Navigate to Files
2. Drag and drop all files
3. Wait for uploads to complete

### Step 3: Verify Files Are Uploaded

SSH into the router and verify:

```routers
/file print
```

You should see all `.rsc`, `.crt`, `.key`, and `.pub` files listed.

### Step 4: Initiate Reset with Bootstrap

**⚠️ WARNING: This will erase all current configuration!**

Run the reset command:

```routers
/system reset-configuration no-defaults=yes skip-backup=yes run-after-reset=bootstrap-complete.rsc
```

What this does:

- `no-defaults=yes` - Don't load default MikroTik configuration
- `skip-backup=yes` - Don't create a backup of current config
- `run-after-reset=bootstrap-complete.rsc` - Run our bootstrap script immediately after reset

The router will:

1. Reset
2. Reboot
3. Automatically run the bootstrap script
4. Take approximately 2-3 minutes to complete

### Step 5: Wait for Bootstrap to Complete

**During bootstrap:**

- Router will reboot (expect 30-60 seconds of downtime)
- Configuration will be applied automatically
- Total process: ~2-3 minutes

**Watch for:**

- Router LED activity
- Network link on ether2 should come back up

### Step 6: Reconnect to Router

After bootstrap completes, reconnect to the management VLAN:

**Option A: Static IP (if your computer doesn't have DHCP yet)**

```bash
# Set your computer to static IP
# IP: 10.42.0.50
# Subnet: 255.255.255.0
# Gateway: 10.42.0.1
# DNS: 10.42.0.1
```

**Option B: DHCP (recommended)**

```bash
# Request DHCP on ether2 connection
# You should get an IP in 10.42.0.20-254 range
```

Access the router:

```bash
# Via HTTPS (using new SSL certificate)
open https://10.42.0.1

# Via SSH (with key authentication)
ssh admin@10.42.0.1

# Or by hostname (after DNS propagates)
ssh admin@relay01.mgmt
```

### Step 7: Verify Configuration

Run these commands to verify everything is configured correctly:

```routers
# Check VLANs
/interface vlan print

# Check IP addresses
/ip address print

# Check bridge ports and VLANs
/interface bridge port print
/interface bridge vlan print

# Check WiFi status
/interface wifi print
/interface wifi monitor wifi1 once
/interface wifi monitor wifi2 once

# Check firewall rules
/ip firewall filter print

# Check DNS configuration
/ip dns print
/ip dns static print

# Check certificates
/certificate print

# Check that 192.168.88.0/24 is gone
/ip pool print
/ip dhcp-server print
```

### Step 8: Test Connectivity

1. **Test Management VLAN (10.42.0.0/24)**
   - Can you access WebUI at https://10.42.0.1?
   - Can you SSH to 10.42.0.1?

2. **Test Homelab VLAN (10.69.0.0/16)**
   - Connect a device to ether3 or ether4
   - Should get DHCP in 10.69.0.20-255.254 range
   - Test internet access

3. **Test 5GHz WiFi (Holonet)**
   - Connect with password: `ions-audibly-topeka-foam-kidnap-caveman`
   - Should get DHCP from default pool (192.168.88.x will be gone after cleanup)
   - Check with: `/interface wifi registration-table print`

4. **Test 2.4GHz WiFi (The Droids You're Looking For)**
   - Connect without password (open network)
   - Should be on IoT VLAN (10.66.0.0/16)
   - Test IoT device connectivity
   - Check with: `/interface wifi registration-table print`

## Troubleshooting

### Bootstrap Script Didn't Run

If you reboot and find the router isn't configured:

1. Check if the file exists: `/file print`
2. Manually import: `/import bootstrap-complete.rsc`
3. Check logs: `/log print`

### Can't Connect After Reset

1. Verify your computer is on 10.42.0.x/24 subnet
2. Try static IP: 10.42.0.50/24
3. Default gateway should be 10.42.0.1
4. If still no access, connect via ether2 directly (management VLAN)

### WiFi2 (2.4GHz) Not Working

If IoT devices can't connect to wifi2:

```routers
# Check if wifi2 is in bridge
/interface bridge port print where interface=wifi2

# Check if wifi2 is in VLAN 66
/interface bridge vlan print where vlan-ids=66

# Check if wifi2 radio is active
/interface wifi monitor wifi2 once

# Check bridge port status (should NOT be INACTIVE)
/interface bridge port print detail where interface=wifi2
```

### SSL Certificate Issues

If HTTPS doesn't work with the wildcard certificate:

```routers
# Check certificate status
/certificate print detail

# Verify www-ssl is using correct cert
/ip service print

# Re-import if needed
/certificate remove [find name~"da-"]
/certificate import file-name=ca.crt passphrase="" name=da-ca
/certificate import file-name=wildcard.crt passphrase="" name=da-wildcard
/certificate import file-name=wildcard.key passphrase="" name=da-wildcard
/ip service set www-ssl certificate=da-wildcard
```

### SSH Key Authentication Not Working

If SSH key login fails :

```routers
# Check if key was imported
/user ssh-keys print

# Check SSH settings
/ip ssh print

# Re-import if needed
/user ssh-keys import user=admin public-key-file=admin@mikrotik.pub

# Verify password login is disabled
/ip ssh set always-allow-password-login=no
```

## Post-Bootstrap Tasks

### 1. Configure DHCP Reservations

Add static leases for your servers:

```routers
# Example: Reserve IPs for K3s nodes
/ip dhcp-server lease add address=10.69.11.0 mac-address=XX:XX:XX:XX:XX:XX server=dhcp2 comment=da-vcx-1
/ip dhcp-server lease add address=10.69.0.12 mac-address=XX:XX:XX:XX:XX:XX server=dhcp2 comment=da-vcx-2
/ip dhcp-server lease add address=10.69.0.13 mac-address=XX:XX:XX:XX:XX:XX server=dhcp2 comment=da-vcx-3
```

### 2. Test Inter-VLAN Access

Verify firewall rules work:

```bash
# From Guest VLAN (10.94.0.x), test Plex access
curl http://10.69.x.x:32400

# From Guest VLAN, test Home Assistant access
curl http://10.69.x.x:8123
```

### 3. Enable VLAN Filtering (if not already enabled)

The bootstrap script enables it, but verify:

```routers
/interface bridge print detail
# Look for: vlan-filtering=yes
```

### 4. Backup Configuration

Once everything is working, create a backup:

```routers
/system backup save name=relay01-bootstrap-$(date +%Y%m%d)
/export file=relay01-config-$(date +%Y%m%d)
```

Download backups to your local machine:

```bash
scp admin@10.42.0.1:/relay01-bootstrap-*.backup ~/backups/
scp admin@10.42.0.1:/relay01-config-*.rsc ~/backups/
```

## Next Steps

### Option 1: Continue with RSC Scripts

Keep managing with RouterOS scripts in the `mikrotik/` directory.

### Option 2: Migrate to Terraform/OpenTofu

Once the bootstrap is working, consider migrating to Infrastructure as Code:

1. Install terraform-routers provider
2. Import existing configuration
3. Manage future changes via HCL
4. Use CI/CD for automated deployments

See [Terraform Provider Documentation](https://registry.terraform.io/providers/terraform-routeros/routeros/latest)

## Summary

After successful bootstrap, you'll have:

- ✅ Clean configuration with no default 192.168.88.0/24 network
- ✅ 5 VLANs configured (Management, Homelab, Trusted, Guest, IoT)
- ✅ Proper SSL certificates installed
- ✅ SSH key authentication (no password login)
- ✅ Firewall rules for security and service access
- ✅ DNS configuration with static entries
- ✅ Both WiFi networks operational
- ✅ All services properly secured

**Access Points:**

- Management: https://10.42.0.1 or https://relay01.mgmt
- SSH: ssh admin@10.42.0.1 (key-based)
- WiFi 5GHz: "Holonet" (password-protected)
- WiFi 2.4GHz: "The Droids You're Looking For" (open, IoT)

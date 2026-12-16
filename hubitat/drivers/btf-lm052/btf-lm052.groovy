/* groovylint-disable CompileStatic, LineLength, NglParseError, NoDef, UnusedImport */
/**
 *  BTF LED Strip Controller (LM052) - Device Driver for Hubitat Elevation
 *
 *     Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 *     in compliance with the License. You may obtain a copy of the License at:
 *
 *         http://www.apache.org/licenses/LICENSE-2.0
 *
 *     Unless required by applicable law or agreed to in writing, software distributed under the License is distributed
 *     on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License
 *     for the specific language governing permissions and limitations under the License.
 *
 *  BTF Lighting LM052, an RGB+CCT strip controller sold as a Tuya TS0505B (_TZB210_tmi0rihb). On/off, level, colour
 *  (hue/saturation) and colour temperature go through rbn.switch, rbn.level and rbn.color on the standard clusters;
 *  `configure` sets up attribute reporting so the hub's state follows changes made elsewhere, and writes nothing else.
 *
 *  Do-not-disturb is a preference, sent on Save Preferences only when changed: Tuya's manufacturer-specific command
 *  0xFA on the standard Color Control cluster, a deliberate, device-specific command, not the stripped 0xEF00 datapoint
 *  path. It has no read-back, so the preference shows the last value this driver sent. The command id comes from
 *  upstream's 'Tuya Advanced Zigbee RGBW Bulb' driver, https://github.com/kkossev/Hubitat, used as a reference only.
 *  This device has no power-restore setting on the standard clusters: 0x0006:0x4003 and Tuya's 0x0006:0x8002 both
 *  answer Unsupported Attribute.
 *
 *  The hub recorded no cluster list for this manufacturer code at join; the fingerprint carries upstream's generic
 *  TS0505B list and matches on model and manufacturer.
 *
 * ver. 0.1.0  2026-12-15 rbn  - on/off, level, colour, colour temperature, reporting, do-not-disturb
 */

static String version() { '0.1.0' }
static String timeStamp() { '2026/12/15 02:30 PM' }
@Field static final Boolean _DEBUG = false

import groovy.transform.Field
import hubitat.device.HubMultiAction
import hubitat.device.Protocol
import hubitat.helper.HexUtils
import hubitat.zigbee.zcl.DataType
import java.util.concurrent.ConcurrentHashMap
import groovy.json.JsonOutput

deviceType = 'Bulb'
@Field static final String DEVICE_TYPE = 'Bulb'

#include rbn.common
#include rbn.switch
#include rbn.level
#include rbn.color

@Field static final Map<String, String> DoNotDisturbOpts = ['0': 'Disabled', '1': 'Enabled']

metadata {
    definition(
        name: 'BTF LED Strip Controller (LM052)',
        importUrl: 'https://raw.githubusercontent.com/jmuchovej/homelab/main/hubitat/drivers/btf-lm052/btf-lm052.bundled.groovy',
        namespace: 'rbn', author: 'John Muchovej', singleThreaded: true)
    {
        fingerprint profileId: '0104', endpointId: '01', inClusters: '0003,0004,0005,0006,1000,0008,0300,EF00,0000', outClusters: '0019,000A', model: 'TS0505B', manufacturer: '_TZB210_tmi0rihb', deviceJoinName: 'BTF LED Strip Controller'
    }

    preferences {
        input name: 'txtEnable', type: 'bool', title: '<b>Enable descriptionText logging</b>', defaultValue: true, description: '<i>Enables command logging.</i>'
        input name: 'logEnable', type: 'bool', title: '<b>Enable debug logging</b>', defaultValue: true, description: '<i>Turns on debug logging for 24 hours.</i>'
        input name: 'doNotDisturb', type: 'enum', title: '<b>Do not disturb</b>', options: DoNotDisturbOpts, description: '<i>Tuya DND mode: two consecutive switches to turn on the light. The device cannot report it: this shows the last value this driver sent.</i>'
    }
}

// ----- refresh and configure: one dispatch each -----

List<String> customRefresh() {
    return refreshRGB()
}

List<String> customConfigureDevice() {
    return configureRGB()
}

void customInitializeVars(final boolean fullInit = false) {
    initVarsRGB(fullInit)
}

void customInitEvents(final boolean fullInit = false) {
    initEventsBulb(fullInit)
}

// Save Preferences: send do-not-disturb only when it differs from what this driver last sent.
void customUpdated() {
    updatedRGB()
    final String dnd = settings.doNotDisturb as String
    if (!DoNotDisturbOpts.containsKey(dnd) || dnd == state.doNotDisturb) { logDebug 'customUpdated: no preference changes'; return }
    state.doNotDisturb = dnd
    state.doNotDisturbSent = new Date().format('yyyy-MM-dd HH:mm:ss', location.timeZone)
    logInfo "customUpdated: sending do-not-disturb ${DoNotDisturbOpts[dnd]}"
    sendZigbeeCommands(zigbee.command(0x0300, 0xFA, [:], 200, dnd == '1' ? '01' : '00'))
}

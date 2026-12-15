/* groovylint-disable CompileStatic, LineLength, NglParseError, NoDef, UnusedImport */
/**
 *  Aqara Door and Window Sensor (MCCGQ11LM) - Device Driver for Hubitat Elevation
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
 *  Contact from the On/Off cluster (0x0006:0x0000, 01 = open), corrected hourly from tag 0x64 of the legacy
 *  Xiaomi 0xFF01 struct, which also carries the battery voltage (decoded by rbn.xiaomi into rbn.battery events).
 *  The switch library is deliberately not included: it would declare a switch and on/off commands a magnet cannot take.
 *
 *  The device is sleepy: reads are answered only while it is awake (a button press), and it takes no reporting
 *  configuration, so `configure` sends nothing. Health status relies on the activity check at a 1-hour interval.
 *
 * ver. 0.1.0  2026-12-14 rbn  - contact, battery from the 0xFF01 struct, activity health check
 * ver. 0.1.1  2026-12-15 rbn  - runtime validated on an MCCGQ11LM (contact, struct battery and contact in both arrival forms, refresh, configure, health offline/online)
 */

static String version() { '0.1.1' }
static String timeStamp() { '2026/12/15 01:46 PM' }
@Field static final Boolean _DEBUG = false

import groovy.transform.Field
import hubitat.device.HubMultiAction
import hubitat.device.Protocol
import hubitat.helper.HexUtils
import hubitat.zigbee.zcl.DataType
import java.util.concurrent.ConcurrentHashMap
import groovy.json.JsonOutput

deviceType = 'ContactSensor'
@Field static final String DEVICE_TYPE = 'ContactSensor'

#include rbn.common
#include rbn.xiaomi
#include rbn.battery

metadata {
    definition(
        name: 'Aqara Door and Window Sensor (MCCGQ11LM)',
        importUrl: 'https://raw.githubusercontent.com/jmuchovej/homelab/main/hubitat/drivers/aqara-mccgq11lm/aqara-mccgq11lm.bundled.groovy',
        namespace: 'rbn', author: 'John Muchovej', singleThreaded: true)
    {
        capability 'Sensor'
        capability 'ContactSensor'
        capability 'Battery'

        attribute 'batteryVoltage', 'number'

        fingerprint endpointId: '01', profileId: '0104', deviceId: '5F01', inClusters: '0000,0003,FFFF,0006', outClusters: '0000,0004,FFFF', manufacturer: 'LUMI', model: 'lumi.sensor_magnet.aq2', deviceJoinName: 'Aqara Door and Window Sensor'
    }

    preferences {
        input name: 'txtEnable', type: 'bool', title: '<b>Enable descriptionText logging</b>', defaultValue: true, description: '<i>Enables command logging.</i>'
        input name: 'logEnable', type: 'bool', title: '<b>Enable debug logging</b>', defaultValue: true, description: '<i>Turns on debug logging for 24 hours.</i>'
    }
}

void customParseOnOffCluster(final Map descMap) {
    if (descMap.attrId == '0000' && descMap.value in ['00', '01']) {
        sendContactEvent(descMap.value == '01' ? 'open' : 'closed')
    }
    else {
        logDebug "customParseOnOffCluster: attribute 0x${descMap.attrId} value ${descMap.value} ignored"
    }
}

void customParseXiaomiLegacyTags(final Map<Integer, Object> tags) {
    final Object raw = tags[0x64]
    if (raw instanceof Number) { sendContactEvent((raw as Integer) == 1 ? 'open' : 'closed') }
    else if (raw != null) { logDebug "customParseXiaomiLegacyTags: tag 0x64 is not a number: ${raw}" }
}

void sendContactEvent(final String value) {
    final String descriptionText = "contact is ${value}"
    if (device.currentValue('contact') != value) { logInfo descriptionText }
    sendEvent(name: 'contact', value: value, type: 'physical', descriptionText: descriptionText)
}

List<String> customRefresh() {
    List<String> cmds = zigbee.readAttribute(0x0006, 0x0000, [:], 200)
    logDebug "customRefresh() : ${cmds}"
    return cmds
}

void customInitializeVars(final boolean fullInit = false) {
    logDebug "customInitializeVars(${fullInit})"
    if (fullInit || settings?.voltageToPercent == null) { device.updateSetting('voltageToPercent', true) }
    if (fullInit || settings?.healthCheckInterval == null) { device.updateSetting('healthCheckInterval', [value: '60', type: 'enum']) }
}

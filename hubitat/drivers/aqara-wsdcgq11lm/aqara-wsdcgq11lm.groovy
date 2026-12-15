/* groovylint-disable CompileStatic, LineLength, NglParseError, NoDef, UnusedImport */
/**
 *  Aqara Temperature and Humidity Sensor (WSDCGQ11LM) - Device Driver for Hubitat Elevation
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
 *  Temperature (0x0402) and humidity (0x0405) through rbn.temperature and rbn.humidity; pressure (0x0403) in hPa
 *  here. Battery voltage arrives in the legacy Xiaomi 0xFF01 struct (decoded by rbn.xiaomi into rbn.battery
 *  events); the struct's duplicate temperature, humidity, and pressure readings are ignored.
 *
 *  The device is sleepy: reads are answered only while it is awake (a button press), and it takes no reporting
 *  configuration, so `configure` sends nothing. Health status relies on the activity check at a 1-hour interval.
 *
 * ver. 0.1.0  2026-12-14 rbn  - temperature, humidity, pressure (hPa), battery from the 0xFF01 struct, activity health check
 * ver. 0.1.1  2026-12-15 rbn  - runtime validated on a WSDCGQ11LM (temperature with offset, humidity, pressure 998 hPa, struct battery, refresh, configure)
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

deviceType = 'THSensor'
@Field static final String DEVICE_TYPE = 'THSensor'

#include rbn.common
#include rbn.xiaomi
#include rbn.battery
#include rbn.temperature
#include rbn.humidity

metadata {
    definition(
        name: 'Aqara Temperature and Humidity Sensor (WSDCGQ11LM)',
        importUrl: 'https://raw.githubusercontent.com/jmuchovej/homelab/main/hubitat/drivers/aqara-wsdcgq11lm/aqara-wsdcgq11lm.bundled.groovy',
        namespace: 'rbn', author: 'John Muchovej', singleThreaded: true)
    {
        capability 'Sensor'
        capability 'PressureMeasurement'
        capability 'Battery'

        attribute 'batteryVoltage', 'number'

        fingerprint profileId: '0104', inClusters: '0000,0003,FFFF,0402,0403,0405', outClusters: '0000,0004,FFFF', manufacturer: 'LUMI', model: 'lumi.weather', deviceJoinName: 'Aqara Temperature and Humidity Sensor'
    }

    preferences {
        input name: 'txtEnable', type: 'bool', title: '<b>Enable descriptionText logging</b>', defaultValue: true, description: '<i>Enables command logging.</i>'
        input name: 'logEnable', type: 'bool', title: '<b>Enable debug logging</b>', defaultValue: true, description: '<i>Turns on debug logging for 24 hours.</i>'
    }
}

void customParsePressureCluster(final Map descMap) {
    if (descMap.attrId != '0000' || descMap.value == null) {
        logDebug "customParsePressureCluster: attribute 0x${descMap.attrId} value ${descMap.value} ignored"
        return
    }
    final int hPa = hexStrToSignedInt(descMap.value)
    if (hPa < 500 || hPa > 2000) {
        logDebug "customParsePressureCluster: ${hPa} hPa is out of range, ignored"
        return
    }
    final String descriptionText = "pressure is ${hPa} hPa"
    logInfo descriptionText
    sendEvent(name: 'pressure', value: hPa, unit: 'hPa', type: 'physical', descriptionText: descriptionText)
}

List<String> customRefresh() {
    List<String> cmds = []
    cmds += zigbee.readAttribute(0x0402, 0x0000, [:], 200)
    cmds += zigbee.readAttribute(0x0403, 0x0000, [:], 200)
    cmds += zigbee.readAttribute(0x0405, 0x0000, [:], 200)
    logDebug "customRefresh() : ${cmds}"
    return cmds
}

void customInitializeVars(final boolean fullInit = false) {
    logDebug "customInitializeVars(${fullInit})"
    if (fullInit || settings?.voltageToPercent == null) { device.updateSetting('voltageToPercent', true) }
    if (fullInit || settings?.healthCheckInterval == null) { device.updateSetting('healthCheckInterval', [value: '60', type: 'enum']) }
}

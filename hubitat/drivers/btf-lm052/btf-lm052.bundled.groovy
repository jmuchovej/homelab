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

// #include rbn.common  -- included at line 99
// #include rbn.switch  -- included at line 1346
// #include rbn.level  -- included at line 1589
// #include rbn.color  -- included at line 1817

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
// /////////////////////////////////////////////////////////////////// Libraries //////////////////////////////////////////////////////////////////////

// ~~~~~ start include rbn.common ~~~~~
library( // rbn.common#L2
    base: 'driver', author: 'Krassimir Kossev', category: 'zigbee', description: 'Common ZCL Library', name: 'common', namespace: 'rbn', // rbn.common#L3
    importUrl: '', documentationLink: '', // rbn.common#L4
    version: '4.1.1' // rbn.common#L5
) // rbn.common#L6
/*
  *  Common ZCL Library
  *
  *  Licensed Virtual the Apache License, Version 2.0 (the "License"); you may not use this file except
  *  in compliance with the License. You may obtain a copy of the License at:
  *
  *      http://www.apache.org/licenses/LICENSE-2.0
  *
  *  Unless required by applicable law or agreed to in writing, software distributed under the License is distributed
  *  on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License
  *  for the specific language governing permissions and limitations under the License.
  *
  *  Forked from https://github.com/kkossev/Hubitat (Libraries/commonLib.groovy) at commit 0bf47407.
  *  Modified for the rbn namespace: Tuya code path removed (0xEF00 cluster handling, E00x pre-parsers in parse(),
  *  Tuya command builders and constants, tuyaTest/tuyaBlackMagic/queryAllTuyaDP, isTuya/updateTuyaVersion); identity;
  *  ClustersMap gains 0xFC31 'InovelliPrivate' so the Inovelli VZM31-SN driver's customParseInovelliPrivateCluster() is dispatched;
  *  parseZdoClusters() logs the binding-table response 0x8033 at debug instead of warning, since customParseZdoClusters() consumes it;
  *  ClustersMap gains 0x0403 'Pressure'; myParseDescriptionAsMap() retypes Aqara 0xFF01/0xFF02 from 0x42 to 0x41 so the value
  *  stays hex, and standardParseBasicCluster() hands those attributes to rbn.xiaomi's parseXiaomiLegacyStruct();
  *  0x0300 ColorControl routed through ClustersMap; the two 0x0300 patches (in parse() and the missing-handler warning) removed.
  *
  * This library is inspired by @w35l3y work on Tuya device driver (Edge project).
  * For a big portions of code all credits go to Jonathan Bradshaw.
  *  Changelog: https://github.com/jmuchovej/homelab/blob/main/hubitat/libraries/common.groovy#L32-L56
*/

String commonLibVersion() { '4.1.1' } // rbn.common#L59
String commonLibStamp() { '2026/08/23 4:28 PM' } // rbn.common#L60

import groovy.transform.Field // rbn.common#L62
import hubitat.device.HubMultiAction // rbn.common#L63
import hubitat.device.Protocol // rbn.common#L64
import hubitat.helper.HexUtils // rbn.common#L65
import hubitat.zigbee.zcl.DataType // rbn.common#L66
import java.util.concurrent.ConcurrentHashMap // rbn.common#L67
import groovy.json.JsonOutput // rbn.common#L68
import groovy.transform.CompileStatic // rbn.common#L69
import java.math.BigDecimal // rbn.common#L70

metadata { // rbn.common#L72
        if (_DEBUG) { // rbn.common#L73
            command 'test', [[name: 'test', type: 'STRING', description: 'test', defaultValue : '']] // rbn.common#L74
            command 'testParse', [[name: 'testParse', type: 'STRING', description: 'testParse', defaultValue : '']] // rbn.common#L75
        } // rbn.common#L76

        capability 'Configuration' // rbn.common#L79
        capability 'Refresh' // rbn.common#L80
        capability 'HealthCheck' // rbn.common#L81
        capability 'PowerSource' // rbn.common#L82

        attribute 'healthStatus', 'enum', ['unknown', 'offline', 'online'] // rbn.common#L85
        attribute 'rtt', 'number' // rbn.common#L86
        attribute '_status_', 'string' // rbn.common#L87

        command 'configure', [[name:"✋ This button can not configure battery-powered 'sleepy' devices. Pair the device again to your hub, without deleting it!"]] // rbn.common#L92
        command 'deviceUtilities', [[name:'⚙️ Advanced administrative and diagnostic commands • Use only when troubleshooting or reconfiguring the device', type: 'ENUM', constraints: ConfigureOpts.keySet() as List<String>]] // rbn.common#L93

        command 'loadAllDefaults', [[name:'⚠️ Erases all preferences, states, scheduled jobs and child devices, then reloads the driver defaults • Use after switching drivers, or when the device was not recognised by an older version']] // rbn.common#L95
        command 'ping', [[name:'📶 Test device connectivity and measure response time • Updates the RTT attribute with round-trip time in milliseconds']] // rbn.common#L96
        command 'refresh', [[name:"🔄 Query the device for current state and update the attributes. • ⚠️ Battery-powered 'sleepy' devices may not respond!"]] // rbn.common#L97

        fingerprint profileId:'0104', endpointId:'F2', inClusters:'', outClusters:'', model:'unknown', manufacturer:'unknown', deviceJoinName: 'Zigbee device affected by Hubitat F2 bug' // rbn.common#L100

    preferences { // rbn.common#L102

        if (device) { // rbn.common#L107
            input name: 'advancedOptions', type: 'bool', title: '<b>Advanced Options</b>', description: 'The advanced options should be already automatically set in an optimal way for your device...Click on the "Save and Close" button when toggling this option!', defaultValue: false // rbn.common#L108
            if (advancedOptions == true) { // rbn.common#L109
                input name: 'healthCheckMethod', type: 'enum', title: '<b>Healthcheck Method</b>', options: HealthcheckMethodOpts.options, defaultValue: HealthcheckMethodOpts.defaultValue, required: true, description: 'Method to check device online/offline status.' // rbn.common#L110
                input name: 'healthCheckInterval', type: 'enum', title: '<b>Healthcheck Interval</b>', options: HealthcheckIntervalOpts.options, defaultValue: HealthcheckIntervalOpts.defaultValue, required: true, description: 'How often the hub will check the device health.<br>3 consecutive failures will result in status "offline"' // rbn.common#L111
                input name: 'ignoreDuplicatedZigbeeMessages', type: 'bool', title: '<b>Ignore Duplicated Zigbee Messages</b>', defaultValue: false, description: 'Ignore identical Zigbee attribute reports received within short time periods to reduce log spam and redundant processing' // rbn.common#L112
                input name: 'traceEnable', type: 'bool', title: '<b>Enable trace logging</b>', defaultValue: false, description: 'Turns on detailed extra trace logging for 30 minutes.' // rbn.common#L113
            } // rbn.common#L114
        } // rbn.common#L115
    } // rbn.common#L116
} // rbn.common#L117

@Field static final Integer IGNORE_DUPLICATED_ZIGBEE_MESSAGES_TIMER = 1000 // rbn.common#L119
@Field static final Integer DIGITAL_TIMER = 5000 // rbn.common#L120
@Field static final Integer REFRESH_TIMER = 6000 // rbn.common#L121
@Field static final Integer DEBOUNCING_TIMER = 300 // rbn.common#L122
@Field static final Integer COMMAND_TIMEOUT = 10 // rbn.common#L123
@Field static final Integer MAX_PING_MILISECONDS = 10000 // rbn.common#L124
@Field static final String  UNKNOWN = 'UNKNOWN' // rbn.common#L125
@Field static final Integer DEFAULT_MIN_REPORTING_TIME = 10 // rbn.common#L126
@Field static final Integer DEFAULT_MAX_REPORTING_TIME = 3600 // rbn.common#L127
@Field static final Integer PRESENCE_COUNT_THRESHOLD = 3 // rbn.common#L128
@Field static final int DELAY_MS = 200 // rbn.common#L129
@Field static final Integer INFO_AUTO_CLEAR_PERIOD = 60 // rbn.common#L130

@Field static final Map HealthcheckMethodOpts = [ // rbn.common#L132
    defaultValue: 1, options: [0: 'Disabled', 1: 'Activity check', 2: 'Periodic polling'] // rbn.common#L133
] // rbn.common#L134
@Field static final Map HealthcheckIntervalOpts = [ // rbn.common#L135
    defaultValue: 240, options: [2: 'Every 2 Mins', 10: 'Every 10 Mins', 30: 'Every 30 Mins', 60: 'Every 1 Hour', 240: 'Every 4 Hours', 720: 'Every 12 Hours'] // rbn.common#L136
] // rbn.common#L137

@Field static final Map ConfigureOpts = [ // rbn.common#L139
    '*** LOAD ALL DEFAULTS ***'  : [key:0, function: 'loadAllDefaults'], // rbn.common#L140
    'Configure the device'       : [key:2, function: 'configureNow'], // rbn.common#L141
    'Reset Statistics'           : [key:9, function: 'resetStatistics'], // rbn.common#L142
    'Delete All Preferences'     : [key:4, function: 'deleteAllSettings'], // rbn.common#L143
    'Delete All Current States'  : [key:5, function: 'deleteAllCurrentStates'], // rbn.common#L144
    'Delete All Scheduled Jobs'  : [key:6, function: 'deleteAllScheduledJobs'], // rbn.common#L145
    'Delete All State Variables' : [key:7, function: 'deleteAllStates'], // rbn.common#L146
    'Delete All Child Devices'   : [key:8, function: 'deleteAllChildDevices'] // rbn.common#L147
] // rbn.common#L148

public boolean isVirtual() { device.controllerType == null || device.controllerType == '' } // rbn.common#L150

public void parse(final String description) { // rbn.common#L156
    Map stateCopy = state // rbn.common#L157
    checkDriverVersion(stateCopy) // rbn.common#L158
    if (state.stats != null) { state.stats?.rxCtr= (state.stats?.rxCtr ?: 0) + 1 } else { state.stats = [:] } // rbn.common#L159
    if (state.lastRx != null) { state.lastRx?.timeStamp = unix2formattedDate(now()) } else { state.lastRx = [:] } // rbn.common#L160
    unscheduleCommandTimeoutCheck(state) // rbn.common#L161
    setHealthStatusOnline(state) // rbn.common#L162

    if (description?.startsWith('zone status')  || description?.startsWith('zone report')) { // rbn.common#L164
        logDebug "parse: zone status: $description" // rbn.common#L165
        if (this.respondsTo('customParseIasMessage')) { customParseIasMessage(description) } // rbn.common#L166
        else if (this.respondsTo('standardParseIasMessage')) { standardParseIasMessage(description) } // rbn.common#L167
        else if (this.respondsTo('parseIasMessage')) { parseIasMessage(description) } // rbn.common#L168
        else { logDebug "ignored IAS zone status (no IAS parser) description: $description" } // rbn.common#L169
        return // rbn.common#L170
    } // rbn.common#L171
    else if (description?.startsWith('enroll request')) { // rbn.common#L172
        logDebug "parse: enroll request: $description" // rbn.common#L173

        if (settings?.logEnable) { logInfo 'Sending IAS enroll response...' } // rbn.common#L175
        List<String> cmds = zigbee.enrollResponse() + zigbee.readAttribute(0x0500, 0x0000) // rbn.common#L176
        logDebug "enroll response: ${cmds}" // rbn.common#L177
        sendZigbeeCommands(cmds) // rbn.common#L178
        return // rbn.common#L179
    } // rbn.common#L180

    final Map descMap = myParseDescriptionAsMap(description) // rbn.common#L182

    if (!isChattyDeviceReport(descMap)) { logDebug "parse: descMap = ${descMap} description=${description }" } // rbn.common#L184
    if (isSpammyDeviceReport(descMap)) { return } // rbn.common#L185

    if (descMap.profileId == '0000') { // rbn.common#L187
        parseZdoClusters(descMap) // rbn.common#L188
        return // rbn.common#L189
    } // rbn.common#L190
    if (descMap.isClusterSpecific == false) { // rbn.common#L191
        parseGeneralCommandResponse(descMap) // rbn.common#L192
        return // rbn.common#L193
    } // rbn.common#L194

    if (standardAndCustomParseCluster(descMap, description)) { return } // rbn.common#L196

    switch (descMap.clusterInt as Integer) { // rbn.common#L198
        case 0x000C : // rbn.common#L199
            if (this.respondsTo('customParseAnalogInputClusterDescription')) { // rbn.common#L200
                customParseAnalogInputClusterDescription(descMap, description) // rbn.common#L201
                descMap.remove('additionalAttrs')?.each { final Map map -> customParseAnalogInputClusterDescription(descMap + map, description) } // rbn.common#L202
            } // rbn.common#L203
            break // rbn.common#L204
        default: // rbn.common#L205
            if (settings.logEnable) { // rbn.common#L206

                String clusterHex = descMap.cluster ?: descMap.clusterId ?: zigbee.convertToHexString(descMap.clusterInt as Integer, 4) // rbn.common#L208
                logWarn "parse: zigbee received <b>unknown cluster:0x${clusterHex} (${descMap.clusterInt})</b> message (${descMap})" // rbn.common#L209
            } // rbn.common#L210
            break // rbn.common#L211
    } // rbn.common#L212
} // rbn.common#L213

@Field static final Map<Integer, String> ClustersMap = [ // rbn.common#L215
    0x0000: 'Basic',             0x0001: 'Power',            0x0003: 'Identify',         0x0004: 'Groups',           0x0005: 'Scenes',       0x0006: 'OnOff',           0x0007:'onOffConfiguration',      0x0008: 'LevelControl', // rbn.common#L216
    0x000C: 'AnalogInput',       0x0012: 'MultistateInput',  0x0020: 'PollControl',      0x0102: 'WindowCovering',   0x0201: 'Thermostat',  0x0204: 'ThermostatConfig', 0x0300: 'ColorControl', // rbn.common#L217
    0x0400: 'Illuminance',       0x0402: 'Temperature',      0x0403: 'Pressure',         0x0405: 'Humidity',        0x0406: 'Occupancy',        0x042A: 'Pm25',         0x0500: 'IAS',             0x0702: 'Metering', // rbn.common#L218
    0x0B04: 'ElectricalMeasure', 0xE001: 'E0001',            0xE002: 'E002',             0xEC03: 'EC03',             0xFC03: 'FC03',            0xFC11: 'FC11',            0xFC7E: 'AirQualityIndex', // rbn.common#L219
    0xFC80: 'FC80',              0xFC81: 'FC81',             0xFCC0: 'XiaomiFCC0',       0xED00: 'ED00',             0xFC31: 'InovelliPrivate' // rbn.common#L220
] // rbn.common#L221

boolean standardAndCustomParseCluster(Map descMap, final String description) { // rbn.common#L225
    Integer clusterInt = descMap.clusterInt as Integer // rbn.common#L226
    String  clusterName = ClustersMap[clusterInt] ?: UNKNOWN // rbn.common#L227

    String  clusterHex = descMap.cluster ?: descMap.clusterId ?: zigbee.convertToHexString(clusterInt, 4) // rbn.common#L229
    if (clusterName == null || clusterName == UNKNOWN) { // rbn.common#L230
        logWarn "standardAndCustomParseCluster: zigbee received <b>unknown cluster:0x${clusterHex} (${clusterInt})</b> message (${descMap})" // rbn.common#L231
        return false // rbn.common#L232
    } // rbn.common#L233
    String customParser = "customParse${clusterName}Cluster" // rbn.common#L234

    if (this.respondsTo(customParser)) { // rbn.common#L236
        this."${customParser}"(descMap) // rbn.common#L237
        descMap.remove('additionalAttrs')?.each { final Map map -> this."${customParser}"(descMap + map) } // rbn.common#L238
        return true // rbn.common#L239
    } // rbn.common#L240
    String standardParser = "standardParse${clusterName}Cluster" // rbn.common#L241

    if (this.respondsTo(standardParser)) { // rbn.common#L243
        this."${standardParser}"(descMap) // rbn.common#L244
        descMap.remove('additionalAttrs')?.each { final Map map -> this."${standardParser}"(descMap + map) } // rbn.common#L245
        return true // rbn.common#L246
    } // rbn.common#L247
    if (device?.getDataValue('model') != 'ZigUSB') { // rbn.common#L248
        logWarn "standardAndCustomParseCluster: <b>Missing</b> ${standardParser} or ${customParser} handler for <b>cluster:0x${clusterHex} (${clusterInt})</b> message (${descMap})" // rbn.common#L249
    } // rbn.common#L250
    return false // rbn.common#L251
} // rbn.common#L252

private static void updateRxStats(final Map state) { // rbn.common#L255
    if (state.stats != null) { state.stats['rxCtr'] = (state.stats['rxCtr'] ?: 0) + 1 } else { state.stats = [:] } // rbn.common#L256
} // rbn.common#L257

public boolean isChattyDeviceReport(final Map descMap)  { // rbn.common#L259
    if (_TRACE_ALL == true) { return false } // rbn.common#L260
    if (this.respondsTo('isSpammyDPsToNotTrace')) { // rbn.common#L261
        return isSpammyDPsToNotTrace(descMap) // rbn.common#L262
    } // rbn.common#L263
    return false // rbn.common#L264
} // rbn.common#L265

public boolean isSpammyDeviceReport(final Map descMap) { // rbn.common#L267
    if (_TRACE_ALL == true) { return false } // rbn.common#L268
    if (this.respondsTo('isSpammyDPsToIgnore')) { // rbn.common#L269
        return isSpammyDPsToIgnore(descMap) // rbn.common#L270
    } // rbn.common#L271
    return false // rbn.common#L272
} // rbn.common#L273

@Field static final Map<Integer, String> ZdoClusterEnum = [ // rbn.common#L275
    0x0002: 'Node Descriptor Request',  0x0005: 'Active Endpoints Request',   0x0006: 'Match Descriptor Request',  0x0022: 'Unbind Request',  0x0013: 'Device announce', 0x0034: 'Management Leave Request', // rbn.common#L276
    0x8002: 'Node Descriptor Response', 0x8004: 'Simple Descriptor Response', 0x8005: 'Active Endpoints Response', 0x801D: 'Extended Simple Descriptor Response', 0x801E: 'Extended Active Endpoint Response', // rbn.common#L277
    0x8021: 'Bind Response',            0x8022: 'Unbind Response',            0x8023: 'Bind Register Response',    0x8034: 'Management Leave Response' // rbn.common#L278
] // rbn.common#L279

private void parseZdoClusters(final Map descMap) { // rbn.common#L282
    if (state.stats == null) { state.stats = [:] } // rbn.common#L283
    final Integer clusterId = descMap.clusterInt as Integer // rbn.common#L284
    final String clusterName = ZdoClusterEnum[clusterId] ?: "UNKNOWN_CLUSTER (0x${descMap.clusterId})" // rbn.common#L285
    final String statusHex = ((List)descMap.data)[1] // rbn.common#L286
    final Integer statusCode = hexStrToUnsignedInt(statusHex) // rbn.common#L287
    final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${statusHex}" // rbn.common#L288
    final String clusterInfo = "${device.displayName} Received ZDO ${clusterName} (0x${descMap.clusterId}) status ${statusName}" // rbn.common#L289
    List<String> cmds = [] // rbn.common#L290
    switch (clusterId) { // rbn.common#L291
        case 0x0005 : // rbn.common#L292
            state.stats['activeEpRqCtr'] = (state.stats['activeEpRqCtr'] ?: 0) + 1 // rbn.common#L293
            if (settings?.logEnable) { log.debug "${clusterInfo}, data=${descMap.data} (Sequence Number:${descMap.data[0]}, data:${descMap.data})" } // rbn.common#L294

            cmds += ["he raw ${device.deviceNetworkId} 0 0 0x8005 {00 00 00 00 01 01} {0x0000}"] // rbn.common#L296
            sendZigbeeCommands(cmds) // rbn.common#L297
            break // rbn.common#L298
        case 0x0006 : // rbn.common#L299
            state.stats['matchDescCtr'] = (state.stats['matchDescCtr'] ?: 0) + 1 // rbn.common#L300
            if (settings?.logEnable) { log.debug "${clusterInfo}, data=${descMap.data} (Sequence Number:${descMap.data[0]}, Input cluster count:${descMap.data[5]} Input cluster: 0x${descMap.data[7] + descMap.data[6]})" } // rbn.common#L301
            cmds += ["he raw ${device.deviceNetworkId} 0 0 0x8006 {00 00 00 00 00} {0x0000}"] // rbn.common#L302
            sendZigbeeCommands(cmds) // rbn.common#L303
            break // rbn.common#L304
        case 0x0013 : // rbn.common#L305
            state.stats['rejoinCtr'] = (state.stats['rejoinCtr'] ?: 0) + 1 // rbn.common#L306
            if (settings?.logEnable) { log.debug "${clusterInfo}, rejoinCtr= ${state.stats['rejoinCtr']}, data=${descMap.data} (Sequence Number:${descMap.data[0]}, Device network ID: ${descMap.data[2] + descMap.data[1]}, Capability Information: ${descMap.data[11]})" } // rbn.common#L307
            break // rbn.common#L308
        case 0x8004 : // rbn.common#L309
            if (settings?.logEnable) { log.debug "${clusterInfo}, data=${descMap.data} (Sequence Number:${descMap.data[0]}, status:${descMap.data[1]}, lenght:${hubitat.helper.HexUtils.hexStringToInt(descMap.data[4])}" } // rbn.common#L310
            if (this.respondsTo('parseSimpleDescriptorResponse')) { parseSimpleDescriptorResponse(descMap) } // rbn.common#L311
            break // rbn.common#L312
        case 0x8005 : // rbn.common#L313
            String endpointCount = descMap.data[4] // rbn.common#L314
            String endpointList = descMap.data[5] // rbn.common#L315
            if (settings?.logEnable) { log.debug "${clusterInfo}, (endpoint response) endpointCount = ${endpointCount}  endpointList = ${endpointList}" } // rbn.common#L316
            break // rbn.common#L317
        case 0x8021 : // rbn.common#L318
            if (settings?.logEnable) { log.debug "${clusterInfo}, data=${descMap.data} (Sequence Number:${descMap.data[0]}, Status: ${descMap.data[1] == '00' ? 'Success' : '<b>Failure</b>'})" } // rbn.common#L319
            break // rbn.common#L320
        case 0x0002 : // rbn.common#L321
        case 0x0036 : // rbn.common#L322
        case 0x8022 : // rbn.common#L323
        case 0x8033 : // rbn.common#L324
        case 0x8034 : // rbn.common#L325
            if (settings?.logEnable) { log.debug "${device.displayName} Unprocessed ZDO command: cluster=${descMap.clusterId} command=${descMap.command} attrId=${descMap.attrId} value=${descMap.value} data=${descMap.data}" } // rbn.common#L326
            break // rbn.common#L327
        default : // rbn.common#L328
            if (settings?.logEnable) { log.warn "${device.displayName} Unprocessed ZDO command: cluster=${descMap.clusterId} command=${descMap.command} attrId=${descMap.attrId} value=${descMap.value} data=${descMap.data}" } // rbn.common#L329
            break // rbn.common#L330
    } // rbn.common#L331
    if (this.respondsTo('customParseZdoClusters')) { customParseZdoClusters(descMap) } // rbn.common#L332
} // rbn.common#L333

private void parseGeneralCommandResponse(final Map descMap) { // rbn.common#L336
    final int commandId = hexStrToUnsignedInt(descMap.command) // rbn.common#L337
    switch (commandId) { // rbn.common#L338
        case 0x01: parseReadAttributeResponse(descMap); break // rbn.common#L339
        case 0x04: parseWriteAttributeResponse(descMap); break // rbn.common#L340
        case 0x07: parseConfigureResponse(descMap); break // rbn.common#L341
        case 0x09: parseReadReportingConfigResponse(descMap); break // rbn.common#L342
        case 0x0B: parseDefaultCommandResponse(descMap); break // rbn.common#L343
        default: // rbn.common#L344
            final String commandName = ZigbeeGeneralCommandEnum[commandId] ?: "UNKNOWN_COMMAND (0x${descMap.command})" // rbn.common#L345
            final String clusterName = clusterLookup(descMap.clusterInt) // rbn.common#L346
            final String status = descMap.data in List ? ((List)descMap.data).last() : descMap.data // rbn.common#L347
            final int statusCode = hexStrToUnsignedInt(status) // rbn.common#L348
            final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${status}" // rbn.common#L349
            if (statusCode > 0x00) { // rbn.common#L350
                log.warn "zigbee ${commandName} ${clusterName} error: ${statusName}" // rbn.common#L351
            } else if (settings.logEnable) { // rbn.common#L352
                log.trace "zigbee ${commandName} ${clusterName}: ${descMap.data}" // rbn.common#L353
            } // rbn.common#L354
            break // rbn.common#L355
    } // rbn.common#L356
} // rbn.common#L357

private void parseReadAttributeResponse(final Map descMap) { // rbn.common#L360
    final List<String> data = descMap.data as List<String> // rbn.common#L361
    final String attribute = data[1] + data[0] // rbn.common#L362
    final int statusCode = hexStrToUnsignedInt(data[2]) // rbn.common#L363
    final String status = ZigbeeStatusEnum[statusCode] ?: "0x${data}" // rbn.common#L364
    if (statusCode > 0x00) { // rbn.common#L365
        logWarn "zigbee read ${clusterLookup(descMap.clusterInt)} attribute 0x${attribute} error: ${status}" // rbn.common#L366
    } // rbn.common#L367
    else { // rbn.common#L368
        logDebug "zigbee read ${clusterLookup(descMap.clusterInt)} attribute 0x${attribute} response: ${status} ${data}" // rbn.common#L369
    } // rbn.common#L370
} // rbn.common#L371

private void parseWriteAttributeResponse(final Map descMap) { // rbn.common#L374
    final String data = descMap.data in List ? ((List)descMap.data).first() : descMap.data // rbn.common#L375
    final int statusCode = hexStrToUnsignedInt(data) // rbn.common#L376
    final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${data}" // rbn.common#L377
    if (statusCode > 0x00) { // rbn.common#L378
        logWarn "zigbee response write ${clusterLookup(descMap.clusterInt)} attribute error: ${statusName}" // rbn.common#L379
    } // rbn.common#L380
    else { // rbn.common#L381
        logDebug "zigbee response write ${clusterLookup(descMap.clusterInt)} attribute response: ${statusName}" // rbn.common#L382
    } // rbn.common#L383
} // rbn.common#L384

private void parseConfigureResponse(final Map descMap) { // rbn.common#L387

    final String status = ((List)descMap.data).first() // rbn.common#L389
    final int statusCode = hexStrToUnsignedInt(status) // rbn.common#L390
    if (statusCode == 0x00 && settings.enableReporting != false) { // rbn.common#L391
        state.reportingEnabled = true // rbn.common#L392
    } // rbn.common#L393
    final String statusName = ZigbeeStatusEnum[statusCode] ?: "0x${status}" // rbn.common#L394
    if (statusCode > 0x00) { // rbn.common#L395
        log.warn "zigbee configure reporting error: ${statusName} ${descMap.data}" // rbn.common#L396
    } else { // rbn.common#L397
        logDebug "zigbee configure reporting response: ${statusName} ${descMap.data}" // rbn.common#L398
    } // rbn.common#L399
} // rbn.common#L400

private void parseReadReportingConfigResponse(final Map descMap) { // rbn.common#L403
    int status = zigbee.convertHexToInt(descMap.data[0]) // rbn.common#L404

    if (status == 0) { // rbn.common#L406

        int min = zigbee.convertHexToInt(descMap.data[6]) * 256 + zigbee.convertHexToInt(descMap.data[5]) // rbn.common#L408
        int max = zigbee.convertHexToInt(descMap.data[8] + descMap.data[7]) // rbn.common#L409
        int delta = 0 // rbn.common#L410
        if (descMap.data.size() >= 11) { // rbn.common#L411
            delta = zigbee.convertHexToInt(descMap.data[10] + descMap.data[9]) // rbn.common#L412
        } // rbn.common#L413
        else if (descMap.data.size() == 10) { // rbn.common#L414
            delta = zigbee.convertHexToInt(descMap.data[9]) // rbn.common#L415
        } // rbn.common#L416
        else { // rbn.common#L417
            logTrace "descMap.data.size = ${descMap.data.size()}" // rbn.common#L418
        } // rbn.common#L419
        logDebug "Received Read Reporting Configuration Response (0x09) for cluster:${descMap.clusterId} attribute:${descMap.data[3] + descMap.data[2]}, data=${descMap.data} (Status: ${descMap.data[0] == '00' ? 'Success' : '<b>Failure</b>'}) min=${min} max=${max} delta=${delta}" // rbn.common#L420
    } // rbn.common#L421
    else { // rbn.common#L422
        logWarn "<b>Not Found (0x8b)</b> Read Reporting Configuration Response for cluster:${descMap.clusterId} attribute:${descMap.data[3] + descMap.data[2]}, data=${descMap.data} (Status: ${descMap.data[0] == '00' ? 'Success' : '<b>Failure</b>'})" // rbn.common#L423
    } // rbn.common#L424
} // rbn.common#L425

private Boolean executeCustomHandler(String handlerName, Object handlerArgs) { // rbn.common#L427
    if (!this.respondsTo(handlerName)) { // rbn.common#L428
        logTrace "executeCustomHandler: function <b>${handlerName}</b> not found" // rbn.common#L429
        return false // rbn.common#L430
    } // rbn.common#L431

    Boolean result = false // rbn.common#L433
    try { // rbn.common#L434
        result = "$handlerName"(handlerArgs) // rbn.common#L435
    } // rbn.common#L436
    catch (e) { // rbn.common#L437
        logWarn "executeCustomHandler: Exception '${e}'caught while processing <b>$handlerName</b>(<b>$handlerArgs</b>) (val=${fncmd}))" // rbn.common#L438
        return false // rbn.common#L439
    } // rbn.common#L440

    return result // rbn.common#L442
} // rbn.common#L443

private void parseDefaultCommandResponse(final Map descMap) { // rbn.common#L446
    final List<String> data = descMap.data as List<String> // rbn.common#L447
    final String commandId = data[0] // rbn.common#L448
    final int statusCode = hexStrToUnsignedInt(data[1]) // rbn.common#L449
    final String status = ZigbeeStatusEnum[statusCode] ?: "0x${data[1]}" // rbn.common#L450
    if (statusCode > 0x00) { // rbn.common#L451
        logWarn "zigbee ${clusterLookup(descMap.clusterInt)} command 0x${commandId} error: ${status}" // rbn.common#L452
    } else { // rbn.common#L453
        logDebug "zigbee ${clusterLookup(descMap.clusterInt)} command 0x${commandId} response: ${status}" // rbn.common#L454

        if (this.respondsTo('customParseDefaultCommandResponse')) { // rbn.common#L456
            customParseDefaultCommandResponse(descMap) // rbn.common#L457
        } // rbn.common#L458
    } // rbn.common#L459
} // rbn.common#L460

@Field static final int ATTRIBUTE_READING_INFO_SET = 0x0000 // rbn.common#L463
@Field static final int FIRMWARE_VERSION_ID = 0x4000 // rbn.common#L464
@Field static final int PING_ATTR_ID = 0x01 // rbn.common#L465

@Field static final Map<Integer, String> ZigbeeStatusEnum = [ // rbn.common#L467
    0x00: 'Success', 0x01: 'Failure', 0x02: 'Not Authorized', 0x80: 'Malformed Command', 0x81: 'Unsupported COMMAND', 0x85: 'Invalid Field', 0x86: 'Unsupported Attribute', 0x87: 'Invalid Value', 0x88: 'Read Only', // rbn.common#L468
    0x89: 'Insufficient Space', 0x8A: 'Duplicate Exists', 0x8B: 'Not Found', 0x8C: 'Unreportable Attribute', 0x8D: 'Invalid Data Type', 0x8E: 'Invalid Selector', 0x94: 'Time out', 0x9A: 'Notification Pending', 0xC3: 'Unsupported Cluster' // rbn.common#L469
] // rbn.common#L470

@Field static final Map<Integer, String> ZigbeeGeneralCommandEnum = [ // rbn.common#L472
    0x00: 'Read Attributes', 0x01: 'Read Attributes Response', 0x02: 'Write Attributes', 0x03: 'Write Attributes Undivided', 0x04: 'Write Attributes Response', 0x05: 'Write Attributes No Response', 0x06: 'Configure Reporting', // rbn.common#L473
    0x07: 'Configure Reporting Response', 0x08: 'Read Reporting Configuration', 0x09: 'Read Reporting Configuration Response', 0x0A: 'Report Attributes', 0x0B: 'Default Response', 0x0C: 'Discover Attributes', 0x0D: 'Discover Attributes Response', // rbn.common#L474
    0x0E: 'Read Attributes Structured', 0x0F: 'Write Attributes Structured', 0x10: 'Write Attributes Structured Response', 0x11: 'Discover Commands Received', 0x12: 'Discover Commands Received Response', 0x13: 'Discover Commands Generated', // rbn.common#L475
    0x14: 'Discover Commands Generated Response', 0x15: 'Discover Attributes Extended', 0x16: 'Discover Attributes Extended Response' // rbn.common#L476
] // rbn.common#L477

@Field static final int ROLLING_AVERAGE_N = 10 // rbn.common#L479
private BigDecimal approxRollingAverage(BigDecimal avgPar, BigDecimal newSample) { // rbn.common#L480
    BigDecimal avg = avgPar // rbn.common#L481
    if (avg == null || avg == 0) { avg = newSample } // rbn.common#L482
    avg -= avg / ROLLING_AVERAGE_N // rbn.common#L483
    avg += newSample / ROLLING_AVERAGE_N // rbn.common#L484
    return avg // rbn.common#L485
} // rbn.common#L486

private void handlePingResponse() { // rbn.common#L488
    Long now = new Date().getTime() // rbn.common#L489
    if (state.lastRx == null) { state.lastRx = [:] } // rbn.common#L490
    state.lastRx['checkInTime'] = now // rbn.common#L491

    int timeRunning = now.toInteger() - (state.lastTx['pingTime'] ?: '0').toInteger() // rbn.common#L493
    if (timeRunning > 0 && timeRunning < MAX_PING_MILISECONDS) { // rbn.common#L494
        state.stats['pingsOK'] = (state.stats['pingsOK'] ?: 0) + 1 // rbn.common#L495
        if (timeRunning < safeToInt((state.stats['pingsMin'] ?: '9999'))) { state.stats['pingsMin'] = timeRunning } // rbn.common#L496
        if (timeRunning > safeToInt((state.stats['pingsMax'] ?: '0')))   { state.stats['pingsMax'] = timeRunning } // rbn.common#L497
        state.stats['pingsAvg'] = approxRollingAverage(safeToDouble(state.stats['pingsAvg']), safeToDouble(timeRunning)) as int // rbn.common#L498
        sendRttEvent() // rbn.common#L499
    } // rbn.common#L500
    else { // rbn.common#L501
        logWarn "unexpected ping timeRunning=${timeRunning} " // rbn.common#L502
    } // rbn.common#L503
    state.states['isPing'] = false // rbn.common#L504
} // rbn.common#L505

@Field static final Map powerSourceOpts =  [ defaultValue: 0, options: [0: 'unknown', 1: 'mains', 2: 'mains', 3: 'battery', 4: 'dc', 5: 'emergency mains', 6: 'emergency mains']] // rbn.common#L512

private void standardParseBasicCluster(final Map descMap) { // rbn.common#L515
    Long now = new Date().getTime() // rbn.common#L516
    if (state.lastRx == null) { state.lastRx = [:] } // rbn.common#L517
    state.lastRx['checkInTime'] = now // rbn.common#L518
    boolean isPing = state.states?.isPing ?: false // rbn.common#L519
    switch (descMap.attrInt as Integer) { // rbn.common#L520
        case 0x0000: // rbn.common#L521
            logDebug "Basic cluster: ZCLVersion = ${descMap?.value}" // rbn.common#L522
            break // rbn.common#L523
        case PING_ATTR_ID: // rbn.common#L524
            if (isPing) { // rbn.common#L525
                handlePingResponse() // rbn.common#L526
            } // rbn.common#L527
            else { // rbn.common#L528
                logTrace "Tuya check-in message (attribute ${descMap.attrId} reported: ${descMap.value})" // rbn.common#L529
            } // rbn.common#L530
            break // rbn.common#L531
        case 0x0004: // rbn.common#L532
            logDebug "received device manufacturer ${descMap?.value}" // rbn.common#L533

            String manufacturer = device.getDataValue('manufacturer') // rbn.common#L535
            if ((manufacturer == null || manufacturer == 'unknown') && (descMap?.value != null)) { // rbn.common#L536
                logWarn "updating device manufacturer from ${manufacturer} to ${descMap?.value}" // rbn.common#L537
                device.updateDataValue('manufacturer', descMap?.value) // rbn.common#L538
            } // rbn.common#L539
            break // rbn.common#L540
        case 0x0005: // rbn.common#L541
            if (isPing) { // rbn.common#L542
                handlePingResponse() // rbn.common#L543
            } // rbn.common#L544
            else { // rbn.common#L545
                logDebug "received device model ${descMap?.value}" // rbn.common#L546

                String model = device.getDataValue('model') // rbn.common#L548
                if ((model == null || model == 'unknown') && (descMap?.value != null)) { // rbn.common#L549
                    logWarn "updating device model from ${model} to ${descMap?.value}" // rbn.common#L550
                    device.updateDataValue('model', descMap?.value) // rbn.common#L551
                } // rbn.common#L552
            } // rbn.common#L553
            break // rbn.common#L554
        case 0x0007: // rbn.common#L555
            String powerSourceReported = powerSourceOpts.options[descMap?.value as int] // rbn.common#L556
            logDebug "received Power source <b>${powerSourceReported}</b> (${descMap?.value})" // rbn.common#L557
            String currentPowerSource = device.getDataValue('powerSource') // rbn.common#L558
            if (currentPowerSource == null || currentPowerSource == 'unknown') { // rbn.common#L559
                logInfo "updating device powerSource from ${currentPowerSource} to ${powerSourceReported}" // rbn.common#L560
                sendEvent(name: 'powerSource', value: powerSourceReported, type: 'physical') // rbn.common#L561
            } // rbn.common#L562
            break // rbn.common#L563
        case 0xFFDF: // rbn.common#L564
            logDebug "Tuya check-in (Cluster Revision=${descMap?.value})" // rbn.common#L565
            break // rbn.common#L566
        case 0xFFE2: // rbn.common#L567
            logDebug "Tuya check-in (AppVersion=${descMap?.value})" // rbn.common#L568
            break // rbn.common#L569
        case [0xFFE0, 0xFFE1, 0xFFE3, 0xFFE4] : // rbn.common#L570
            logTrace "Tuya attribute ${descMap?.attrId} value=${descMap?.value}" // rbn.common#L571
            break // rbn.common#L572
        case 0xFFFE: // rbn.common#L573
            logTrace "Tuya attributeReportingStatus (attribute FFFE) value=${descMap?.value}" // rbn.common#L574
            break // rbn.common#L575
        case FIRMWARE_VERSION_ID: // rbn.common#L576
            final String version = descMap.value ?: 'unknown' // rbn.common#L577
            logInfo "device firmware version is ${version}" // rbn.common#L578
            updateDataValue('softwareBuild', version) // rbn.common#L579
            break // rbn.common#L580
        case [0xFF01, 0xFF02]: // rbn.common#L581
            if (this.respondsTo('parseXiaomiLegacyStruct')) { parseXiaomiLegacyStruct(descMap) } // rbn.common#L582
            else { logDebug "Basic cluster attribute 0x${descMap.attrId} (Xiaomi struct, no decoder included): ${descMap.value}" } // rbn.common#L583
            break // rbn.common#L584
        default: // rbn.common#L585
            logDebug "zigbee received unknown Basic cluster attribute 0x${descMap.attrId} (value ${descMap.value})" // rbn.common#L586
            break // rbn.common#L587
    } // rbn.common#L588
} // rbn.common#L589

private void standardParsePollControlCluster(final Map descMap) { // rbn.common#L591
    switch (descMap.attrInt as Integer) { // rbn.common#L592
        case 0x0000: logDebug "PollControl cluster: CheckInInterval = ${descMap?.value}" ; break // rbn.common#L593
        case 0x0001: logDebug "PollControl cluster: LongPollInterval = ${descMap?.value}" ; break // rbn.common#L594
        case 0x0002: logDebug "PollControl cluster: ShortPollInterval = ${descMap?.value}" ; break // rbn.common#L595
        case 0x0003: logDebug "PollControl cluster: FastPollTimeout = ${descMap?.value}" ; break // rbn.common#L596
        case 0x0004: logDebug "PollControl cluster: CheckInIntervalMin = ${descMap?.value}" ; break // rbn.common#L597
        case 0x0005: logDebug "PollControl cluster: LongPollIntervalMin = ${descMap?.value}" ; break // rbn.common#L598
        case 0x0006: logDebug "PollControl cluster: FastPollTimeoutMax = ${descMap?.value}" ; break // rbn.common#L599
        default: logDebug "zigbee received unknown PollControl cluster attribute 0x${descMap.attrId} (value ${descMap.value})" ; break // rbn.common#L600
    } // rbn.common#L601
} // rbn.common#L602

public void clearIsDigital()        { state.states['isDigital'] = false } // rbn.common#L604
void switchDebouncingClear() { state.states['debounce']  = false } // rbn.common#L605
void isRefreshRequestClear() { state.states['isRefresh'] = false } // rbn.common#L606

Map myParseDescriptionAsMap(String description) { // rbn.common#L608
    Map descMap = [:] // rbn.common#L609

    if (isAqara()) { description = description.replace('01FF42', '01FF41').replace('02FF42', '02FF41') } // rbn.common#L611
    try { // rbn.common#L612
        descMap = zigbee.parseDescriptionAsMap(description) // rbn.common#L613
    } // rbn.common#L614
    catch (e1) { // rbn.common#L615
        logWarn "exception ${e1} caught while parseDescriptionAsMap <b>myParseDescriptionAsMap</b> description:  ${description}" // rbn.common#L616

        descMap = [:] // rbn.common#L618
        try { // rbn.common#L619
            descMap += description.replaceAll('\\[|\\]', '').split(',').collectEntries { entry -> // rbn.common#L620
                List<String> pair = entry.split(':') // rbn.common#L621
                [(pair.first().trim()): pair.last().trim()] // rbn.common#L622
            } // rbn.common#L623
        } // rbn.common#L624
        catch (e2) { // rbn.common#L625
            logWarn "exception ${e2} caught while parsing using an alternative method <b>myParseDescriptionAsMap</b> description:  ${description}" // rbn.common#L626
            return [:] // rbn.common#L627
        } // rbn.common#L628
        logDebug "alternative method parsing success: descMap=${descMap}" // rbn.common#L629
    } // rbn.common#L630
    return descMap // rbn.common#L631
} // rbn.common#L632

public String intTo16bitUnsignedHex(int value) { // rbn.common#L634
    String hexStr = zigbee.convertToHexString(value.toInteger(), 4) // rbn.common#L635
    return new String(hexStr.substring(2, 4) + hexStr.substring(0, 2)) // rbn.common#L636
} // rbn.common#L637

public String intTo8bitUnsignedHex(int value) { // rbn.common#L639
    return zigbee.convertToHexString(value.toInteger(), 2) // rbn.common#L640
} // rbn.common#L641

public void aqaraBlackMagic() { // rbn.common#L643
    List<String> cmds = [] // rbn.common#L644
    if (this.respondsTo('customAqaraBlackMagic')) { // rbn.common#L645
        cmds = customAqaraBlackMagic() // rbn.common#L646
    } // rbn.common#L647
    if (cmds != null && !cmds.isEmpty()) { // rbn.common#L648
        logDebug 'sending aqaraBlackMagic()' // rbn.common#L649
        sendZigbeeCommands(cmds) // rbn.common#L650
        return // rbn.common#L651
    } // rbn.common#L652
    logDebug 'aqaraBlackMagic() was SKIPPED' // rbn.common#L653
} // rbn.common#L654

public List<String> initializeDevice() { // rbn.common#L657
    List<String> cmds = [] // rbn.common#L658
    logInfo 'initializeDevice...' // rbn.common#L659
    if (this.respondsTo('customInitializeDevice')) { // rbn.common#L660
        List<String> customCmds = customInitializeDevice() // rbn.common#L661
        if (customCmds != null && !customCmds.isEmpty()) { cmds +=  customCmds } // rbn.common#L662
    } // rbn.common#L663
    else { logDebug 'no customInitializeDevice method defined' } // rbn.common#L664
    logDebug "initializeDevice(): cmds=${cmds}" // rbn.common#L665
    return cmds // rbn.common#L666
} // rbn.common#L667

public List<String> configureDevice() { // rbn.common#L670
    List<String> cmds = [] // rbn.common#L671
    logInfo 'configureDevice...' // rbn.common#L672
    if (this.respondsTo('customConfigureDevice')) { // rbn.common#L673
        List<String> customCmds = customConfigureDevice() // rbn.common#L674
        if (customCmds != null && !customCmds.isEmpty()) { cmds +=  customCmds } // rbn.common#L675
    } // rbn.common#L676
    else { logDebug 'no customConfigureDevice method defined' } // rbn.common#L677

    logDebug "configureDevice(): cmds=${cmds}" // rbn.common#L679
    return cmds // rbn.common#L680
} // rbn.common#L681

List<String> customHandlers(final List customHandlersList) { // rbn.common#L689
    List<String> cmds = [] // rbn.common#L690
    if (customHandlersList != null && !customHandlersList.isEmpty()) { // rbn.common#L691
        customHandlersList.each { handler -> // rbn.common#L692
            if (this.respondsTo(handler)) { // rbn.common#L693
                List<String> customCmds = this."${handler}"() // rbn.common#L694
                if (customCmds != null && !customCmds.isEmpty()) { cmds +=  customCmds } // rbn.common#L695
            } // rbn.common#L696
        } // rbn.common#L697
    } // rbn.common#L698
    return cmds // rbn.common#L699
} // rbn.common#L700

public void refresh() { // rbn.common#L702
    logDebug "refresh()... DEVICE_TYPE is ${DEVICE_TYPE} model=${device.getDataValue('model')} manufacturer=${device.getDataValue('manufacturer')}" // rbn.common#L703
    checkDriverVersion(state) // rbn.common#L704
    List<String> cmds = [], customCmds = [] // rbn.common#L705
    if (this.respondsTo('customRefresh')) { // rbn.common#L706
        customCmds = customRefresh() // rbn.common#L707
        if (customCmds != null && !customCmds.isEmpty()) { cmds +=  customCmds } else { logDebug 'no customRefresh method defined' } // rbn.common#L708
    } // rbn.common#L709
    else { // rbn.common#L710
        customCmds = customHandlers(['onOffRefresh', 'groupsRefresh', 'batteryRefresh', 'levelRefresh', 'temperatureRefresh', 'humidityRefresh', 'illuminanceRefresh']) // rbn.common#L711
        if (customCmds != null && !customCmds.isEmpty()) { cmds +=  customCmds } else { logDebug 'no libraries refresh() defined' } // rbn.common#L712
    } // rbn.common#L713
    if (cmds != null && !cmds.isEmpty()) { // rbn.common#L714
        logDebug "refresh() cmds=${cmds}" // rbn.common#L715
        setRefreshRequest() // rbn.common#L716
        sendZigbeeCommands(cmds) // rbn.common#L717
    } // rbn.common#L718
    else { // rbn.common#L719
        logDebug "no refresh() commands defined for device type ${DEVICE_TYPE}" // rbn.common#L720
    } // rbn.common#L721
} // rbn.common#L722

public void setRefreshRequest()   { if (state.states == null) { state.states = [:] } ; state.states['isRefresh'] = true; runInMillis(REFRESH_TIMER, 'clearRefreshRequest', [overwrite: true]) } // rbn.common#L724
public void clearRefreshRequest() { if (state.states == null) { state.states = [:] } ; state.states['isRefresh'] = false } // rbn.common#L725
public void clearInfoEvent()      { sendInfoEvent('clear') } // rbn.common#L726

public void sendInfoEvent(String info=null) { // rbn.common#L728
    if (info == null || info == 'clear') { // rbn.common#L729
        logDebug 'clearing the Status event' // rbn.common#L730
        sendEvent(name: '_status_', value: 'clear', type: 'digital') // rbn.common#L731
    } // rbn.common#L732
    else { // rbn.common#L733
        logInfo "${info}" // rbn.common#L734
        sendEvent(name: '_status_', value: info, type: 'digital') // rbn.common#L735
        runIn(INFO_AUTO_CLEAR_PERIOD, 'clearInfoEvent') // rbn.common#L736
    } // rbn.common#L737
} // rbn.common#L738

public void ping() { // rbn.common#L740
    if (state.lastTx == null ) { state.lastTx = [:] } ; state.lastTx['pingTime'] = new Date().getTime() // rbn.common#L741
    if (state.states == null ) { state.states = [:] } ; state.states['isPing'] = true // rbn.common#L742
    scheduleCommandTimeoutCheck() // rbn.common#L743
    int  pingAttr = (device.getDataValue('manufacturer') == 'SONOFF') ? 0x05 : PING_ATTR_ID // rbn.common#L744
    if (isVirtual()) { runInMillis(10, 'virtualPong') } // rbn.common#L745
    else if (device.getDataValue('manufacturer') == 'Aqara') { // rbn.common#L746
        logDebug 'Aqara device ping...' // rbn.common#L747
        sendZigbeeCommands(zigbee.readAttribute(zigbee.BASIC_CLUSTER, pingAttr, [destEndpoint: 0x01], 0) ) // rbn.common#L748
    } // rbn.common#L749
    else { sendZigbeeCommands(zigbee.readAttribute(zigbee.BASIC_CLUSTER, pingAttr, [:], 0) ) } // rbn.common#L750
    logDebug 'ping...' // rbn.common#L751
} // rbn.common#L752

private void virtualPong() { // rbn.common#L754
    logDebug 'virtualPing: pong!' // rbn.common#L755
    Long now = new Date().getTime() // rbn.common#L756
    int timeRunning = now.toInteger() - (state.lastTx['pingTime'] ?: '0').toInteger() // rbn.common#L757
    if (timeRunning > 0 && timeRunning < MAX_PING_MILISECONDS) { // rbn.common#L758
        state.stats['pingsOK'] = (state.stats['pingsOK'] ?: 0) + 1 // rbn.common#L759
        if (timeRunning < safeToInt((state.stats['pingsMin'] ?: '9999'))) { state.stats['pingsMin'] = timeRunning } // rbn.common#L760
        if (timeRunning > safeToInt((state.stats['pingsMax'] ?: '0')))   { state.stats['pingsMax'] = timeRunning } // rbn.common#L761
        state.stats['pingsAvg'] = approxRollingAverage(safeToDouble(state.stats['pingsAvg']), safeToDouble(timeRunning)) as int // rbn.common#L762
        sendRttEvent() // rbn.common#L763
    } // rbn.common#L764
    else { // rbn.common#L765
        logWarn "unexpected ping timeRunning=${timeRunning} " // rbn.common#L766
    } // rbn.common#L767
    state.states['isPing'] = false // rbn.common#L768
    unscheduleCommandTimeoutCheck(state) // rbn.common#L769
} // rbn.common#L770

public void sendRttEvent( String value=null) { // rbn.common#L772
    Long now = new Date().getTime() // rbn.common#L773
    if (state.lastTx == null ) { state.lastTx = [:] } // rbn.common#L774
    int timeRunning = now.toInteger() - (state.lastTx['pingTime'] ?: now).toInteger() // rbn.common#L775
    String descriptionText = "Round-trip time is ${timeRunning} ms (min=${state.stats['pingsMin']} max=${state.stats['pingsMax']} average=${state.stats['pingsAvg']})" // rbn.common#L776
    if (value == null) { // rbn.common#L777
        logInfo "${descriptionText}" // rbn.common#L778
        sendEvent(name: 'rtt', value: timeRunning, descriptionText: descriptionText, unit: 'ms', type: 'physical') // rbn.common#L779
    } // rbn.common#L780
    else { // rbn.common#L781
        descriptionText = "Round-trip time : ${value}" // rbn.common#L782
        logInfo "${descriptionText}" // rbn.common#L783
        sendEvent(name: 'rtt', value: value, descriptionText: descriptionText, type: 'physical') // rbn.common#L784
    } // rbn.common#L785
} // rbn.common#L786

private String clusterLookup(final Object cluster) { // rbn.common#L788
    if (cluster != null) { // rbn.common#L789
        return zigbee.clusterLookup(cluster.toInteger()) ?: "private cluster 0x${intToHexStr(cluster.toInteger())}" // rbn.common#L790
    } // rbn.common#L791
    logWarn 'cluster is NULL!' // rbn.common#L792
    return 'NULL' // rbn.common#L793
} // rbn.common#L794

private void scheduleCommandTimeoutCheck(int delay = COMMAND_TIMEOUT) { // rbn.common#L796
    if (state.states == null) { state.states = [:] } // rbn.common#L797
    state.states['isTimeoutCheck'] = true // rbn.common#L798
    runIn(delay, 'deviceCommandTimeout') // rbn.common#L799
} // rbn.common#L800

void unscheduleCommandTimeoutCheck(final Map state) { // rbn.common#L803
    if (state.states == null) { state.states = [:] } // rbn.common#L804
    if (state.states['isTimeoutCheck'] == true) { // rbn.common#L805
        state.states['isTimeoutCheck'] = false // rbn.common#L806
        unschedule('deviceCommandTimeout') // rbn.common#L807
    } // rbn.common#L808
} // rbn.common#L809

void deviceCommandTimeout() { // rbn.common#L811
    logWarn 'no response received (sleepy device or offline?)' // rbn.common#L812
    sendRttEvent('timeout') // rbn.common#L813
    state.stats['pingsFail'] = (state.stats['pingsFail'] ?: 0) + 1 // rbn.common#L814
    if (state.health?.isHealthCheck == true) { // rbn.common#L815
        logWarn 'device health check failed!' // rbn.common#L816
        state.health?.checkCtr3 = (state.health?.checkCtr3 ?: 0 ) + 1 // rbn.common#L817
        if (state.health?.checkCtr3 >= PRESENCE_COUNT_THRESHOLD) { // rbn.common#L818
            if ((device.currentValue('healthStatus') ?: 'unknown') != 'offline' ) { // rbn.common#L819
                sendHealthStatusEvent('offline') // rbn.common#L820
            } // rbn.common#L821
        } // rbn.common#L822
        state.health['isHealthCheck'] = false // rbn.common#L823
    } // rbn.common#L824
} // rbn.common#L825

private void scheduleDeviceHealthCheck(final int intervalMins, final int healthMethod) { // rbn.common#L827
    if (healthMethod == 1 || healthMethod == 2)  { // rbn.common#L828
        String cron = getCron( intervalMins * 60 ) // rbn.common#L829
        schedule(cron, 'deviceHealthCheck') // rbn.common#L830
        logDebug "deviceHealthCheck is scheduled every ${intervalMins} minutes" // rbn.common#L831
    } // rbn.common#L832
    else { // rbn.common#L833
        logWarn 'deviceHealthCheck is not scheduled!' // rbn.common#L834
        unschedule('deviceHealthCheck') // rbn.common#L835
    } // rbn.common#L836
} // rbn.common#L837

private void unScheduleDeviceHealthCheck() { // rbn.common#L839
    unschedule('deviceHealthCheck') // rbn.common#L840
    device.deleteCurrentState('healthStatus') // rbn.common#L841
    logWarn 'device health check is disabled!' // rbn.common#L842
} // rbn.common#L843

private void setHealthStatusOnline(Map state) { // rbn.common#L846
    if (state.health == null) { state.health = [:] } // rbn.common#L847
    state.health['checkCtr3']  = 0 // rbn.common#L848
    if (!((device.currentValue('healthStatus') ?: 'unknown') in ['online'])) { // rbn.common#L849
        sendHealthStatusEvent('online') // rbn.common#L850
        logInfo 'is now online!' // rbn.common#L851
    } // rbn.common#L852
} // rbn.common#L853

private void deviceHealthCheck() { // rbn.common#L855
    checkDriverVersion(state) // rbn.common#L856
    if (state.health == null) { state.health = [:] } // rbn.common#L857
    int ctr = state.health['checkCtr3'] ?: 0 // rbn.common#L858
    if (ctr  >= PRESENCE_COUNT_THRESHOLD) { // rbn.common#L859
        if ((device.currentValue('healthStatus') ?: 'unknown') != 'offline' ) { // rbn.common#L860
            logWarn 'not present!' // rbn.common#L861
            sendHealthStatusEvent('offline') // rbn.common#L862
        } // rbn.common#L863
    } // rbn.common#L864
    else { // rbn.common#L865
        logDebug "deviceHealthCheck - online (notPresentCounter=${(ctr + 1)})" // rbn.common#L866
    } // rbn.common#L867
    state.health['checkCtr3'] = ctr + 1 // rbn.common#L868

    if (settings?.healthCheckMethod as int == 2) { // rbn.common#L870
        state.health['isHealthCheck'] = true // rbn.common#L871
        ping() // rbn.common#L872
    } // rbn.common#L873
} // rbn.common#L874

private void sendHealthStatusEvent(final String value) { // rbn.common#L876
    String descriptionText = "healthStatus changed to ${value}" // rbn.common#L877
    sendEvent(name: 'healthStatus', value: value, descriptionText: descriptionText, isStateChange: true, type: 'digital') // rbn.common#L878
    if (value == 'online') { // rbn.common#L879
        logInfo "${descriptionText}" // rbn.common#L880
    } // rbn.common#L881
    else { // rbn.common#L882
        if (settings?.txtEnable) { log.warn "${device.displayName} <b>${descriptionText}</b>" } // rbn.common#L883
    } // rbn.common#L884
} // rbn.common#L885

void updated() { // rbn.common#L888
    logInfo 'updated()...' // rbn.common#L889
    checkDriverVersion(state) // rbn.common#L890
    logInfo"driver version ${driverVersionAndTimeStamp()}" // rbn.common#L891
    unschedule() // rbn.common#L892

    if (settings.logEnable) { // rbn.common#L894
        logTrace(settings.toString()) // rbn.common#L895
        runIn(86400, 'logsOff') // rbn.common#L896
    } // rbn.common#L897
    if (settings.traceEnable) { // rbn.common#L898
        logTrace(settings.toString()) // rbn.common#L899
        runIn(1800, 'traceOff') // rbn.common#L900
    } // rbn.common#L901

    final int healthMethod = (settings.healthCheckMethod as Integer) ?: 0 // rbn.common#L903
    if (healthMethod == 1 || healthMethod == 2) { // rbn.common#L904

        final int interval = (settings.healthCheckInterval as Integer) ?: 0 // rbn.common#L906
        if (interval > 0) { // rbn.common#L907

            log.info "scheduling health check every ${interval} minutes by ${HealthcheckMethodOpts.options[healthMethod]} method" // rbn.common#L909
            scheduleDeviceHealthCheck(interval, healthMethod) // rbn.common#L910
        } // rbn.common#L911
    } // rbn.common#L912
    else { // rbn.common#L913
        unScheduleDeviceHealthCheck() // rbn.common#L914
        log.info 'Health Check is disabled!' // rbn.common#L915
    } // rbn.common#L916
    if (this.respondsTo('customUpdated')) { // rbn.common#L917
        customUpdated() // rbn.common#L918
    } // rbn.common#L919

    sendInfoEvent('updated') // rbn.common#L921
} // rbn.common#L922

private void logsOff() { // rbn.common#L924
    logInfo 'debug logging disabled...' // rbn.common#L925
    device.updateSetting('logEnable', [value: 'false', type: 'bool']) // rbn.common#L926
} // rbn.common#L927
private void traceOff() { // rbn.common#L928
    logInfo 'trace logging disabled...' // rbn.common#L929
    device.updateSetting('traceEnable', [value: 'false', type: 'bool']) // rbn.common#L930
} // rbn.common#L931

public void deviceUtilities(String command = null) { // rbn.common#L934
    logInfo "deviceUtilities(${command})..." // rbn.common#L935
    if (command == null || !(command in (ConfigureOpts.keySet() as List))) { // rbn.common#L936
        configureHelp(command) // rbn.common#L937
        return // rbn.common#L938
    } // rbn.common#L939

    String func // rbn.common#L941
    try { // rbn.common#L942
        func = ConfigureOpts[command]?.function // rbn.common#L943
        "$func"() // rbn.common#L944
    } // rbn.common#L945
    catch (e) { // rbn.common#L946
        logWarn "Exception ${e} caught while processing <b>$func</b>(<b>$value</b>)" // rbn.common#L947
        return // rbn.common#L948
    } // rbn.common#L949
    logInfo "executed '${func}'" // rbn.common#L950
} // rbn.common#L951

void configureHelp(final String val = null) { // rbn.common#L954
    logInfo "select one of the commands from the list: ${ConfigureOpts.keySet() as List}" // rbn.common#L955
    sendInfoEvent('Please select a command from the drop-down list') // rbn.common#L956
} // rbn.common#L957

public void loadAllDefaults() { // rbn.common#L959
    logDebug 'loadAllDefaults() !!!' // rbn.common#L960
    deleteAllSettings() // rbn.common#L961
    deleteAllCurrentStates() // rbn.common#L962
    deleteAllScheduledJobs() // rbn.common#L963
    deleteAllStates() // rbn.common#L964
    deleteAllChildDevices() // rbn.common#L965

    initialize() // rbn.common#L967
    configureNow() // rbn.common#L968
    updated() // rbn.common#L969
    sendInfoEvent('All Defaults Loaded! F5 to refresh') // rbn.common#L970
} // rbn.common#L971

private void configureNow() { // rbn.common#L973
    configure() // rbn.common#L974
} // rbn.common#L975

void configure() { // rbn.common#L982
    List<String> cmds = [] // rbn.common#L983
    if (state.stats == null) { state.stats = [:] } ; state.stats.cfgCtr = (state.stats.cfgCtr ?: 0) + 1 // rbn.common#L984
    logInfo "configure()... cfgCtr=${state.stats.cfgCtr}" // rbn.common#L985
    logDebug "configure(): settings: $settings" // rbn.common#L986
    aqaraBlackMagic() // rbn.common#L987
    List<String> initCmds = initializeDevice() // rbn.common#L988
    if (initCmds != null && !initCmds.isEmpty()) { cmds += initCmds } // rbn.common#L989
    List<String> cfgCmds = configureDevice() // rbn.common#L990
    if (cfgCmds != null && !cfgCmds.isEmpty()) { cmds += cfgCmds } // rbn.common#L991
    if (cmds != null && !cmds.isEmpty()) { // rbn.common#L992
        sendZigbeeCommands(cmds) // rbn.common#L993
        logDebug "configure(): sent cmds = ${cmds}" // rbn.common#L994
        sendInfoEvent('sent device configuration') // rbn.common#L995
    } // rbn.common#L996
    else { // rbn.common#L997
        logDebug "configure(): no commands defined for device type ${DEVICE_TYPE}" // rbn.common#L998
    } // rbn.common#L999
} // rbn.common#L1000

void installed() { // rbn.common#L1003
    if (state.stats == null) { state.stats = [:] } ; state.stats.instCtr = (state.stats.instCtr ?: 0) + 1 // rbn.common#L1004
    logInfo "installed()... instCtr=${state.stats.instCtr}" // rbn.common#L1005

    sendEvent(name: 'healthStatus', value: 'unknown', descriptionText: 'device was installed', type: 'digital') // rbn.common#L1007
    sendEvent(name: 'powerSource',  value: 'unknown', descriptionText: 'device was installed', type: 'digital') // rbn.common#L1008
    sendInfoEvent('installed') // rbn.common#L1009
    runIn(3, 'updated') // rbn.common#L1010
    runIn(5, 'queryPowerSource') // rbn.common#L1011
} // rbn.common#L1012

private void queryPowerSource() { // rbn.common#L1014
    sendZigbeeCommands(zigbee.readAttribute(zigbee.BASIC_CLUSTER, 0x0007, [:], 0)) // rbn.common#L1015
} // rbn.common#L1016

private void initialize() { // rbn.common#L1019
    if (state.stats == null) { state.stats = [:] } ; state.stats.initCtr = (state.stats.initCtr ?: 0) + 1 // rbn.common#L1020
    logDebug "initialize()... initCtr=${state.stats.initCtr}" // rbn.common#L1021
    if (device.getDataValue('powerSource') == null) { // rbn.common#L1022
        logDebug "initializing device powerSource 'unknown'" // rbn.common#L1023
        sendEvent(name: 'powerSource', value: 'unknown', type: 'digital') // rbn.common#L1024
    } // rbn.common#L1025
    if (this.respondsTo('customInitialize')) { customInitialize() } // rbn.common#L1026
    initializeVars(fullInit = true) // rbn.common#L1027
    updateAqaraVersion() // rbn.common#L1028
} // rbn.common#L1029

static Integer safeToInt(Object val, Integer defaultVal=0) { // rbn.common#L1037
    return "${val}"?.isInteger() ? "${val}".toInteger() : defaultVal // rbn.common#L1038
} // rbn.common#L1039

static Double safeToDouble(Object val, Double defaultVal=0.0) { // rbn.common#L1041
    return "${val}"?.isDouble() ? "${val}".toDouble() : defaultVal // rbn.common#L1042
} // rbn.common#L1043

static BigDecimal safeToBigDecimal(Object val, BigDecimal defaultVal=0.0) { // rbn.common#L1045
    return "${val}"?.isBigDecimal() ? "${val}".toBigDecimal() : defaultVal // rbn.common#L1046
} // rbn.common#L1047

public void sendZigbeeCommands(List<String> cmd) { // rbn.common#L1049
    if (cmd == null || cmd.isEmpty()) { // rbn.common#L1050
        logWarn "sendZigbeeCommands: list is empty! cmd=${cmd}" // rbn.common#L1051
        return // rbn.common#L1052
    } // rbn.common#L1053
    hubitat.device.HubMultiAction allActions = new hubitat.device.HubMultiAction() // rbn.common#L1054
    cmd.each { // rbn.common#L1055
        if (it == null || it.isEmpty() || it == 'null') { // rbn.common#L1056
            logWarn "sendZigbeeCommands it: no commands to send! it=${it} (cmd=${cmd})" // rbn.common#L1057
            return // rbn.common#L1058
        } // rbn.common#L1059
        allActions.add(new hubitat.device.HubAction(it, hubitat.device.Protocol.ZIGBEE)) // rbn.common#L1060
        if (state.stats != null) { state.stats['txCtr'] = (state.stats['txCtr'] ?: 0) + 1 } else { state.stats = [:] } // rbn.common#L1061
    } // rbn.common#L1062
    if (state.lastTx != null) { state.lastTx['cmdTime'] = now() } else { state.lastTx = [:] } // rbn.common#L1063
    sendHubCommand(allActions) // rbn.common#L1064
    logDebug "sendZigbeeCommands: sent cmd=${cmd}" // rbn.common#L1065
} // rbn.common#L1066

private String driverVersionAndTimeStamp() { version() + ' ' + timeStamp() + ((_DEBUG) ? ' (debug version!) ' : ' ') + "(${device.getDataValue('model')} ${device.getDataValue('manufacturer')}) (${getModel()} ${location.hub.firmwareVersionString})" } // rbn.common#L1068

private String getDeviceInfo() { // rbn.common#L1070
    return "model=${device.getDataValue('model')} manufacturer=${device.getDataValue('manufacturer')} destinationEP=${state.destinationEP ?: UNKNOWN} <b>deviceProfile=${state.deviceProfile ?: UNKNOWN}</b>" // rbn.common#L1071
} // rbn.common#L1072

public String getDestinationEP() { // rbn.common#L1074
    return state.destinationEP ?: device.endpointId ?: '01' // rbn.common#L1075
} // rbn.common#L1076

public void checkDriverVersion(final Map stateCopy) { // rbn.common#L1079
    if (stateCopy.driverVersion == null || driverVersionAndTimeStamp() != stateCopy.driverVersion) { // rbn.common#L1080
        logDebug "checkDriverVersion: updating the settings from the current driver version ${stateCopy.driverVersion} to the new version ${driverVersionAndTimeStamp()}" // rbn.common#L1081
        sendInfoEvent("Updated to version ${driverVersionAndTimeStamp()} from version ${stateCopy.driverVersion ?: 'unknown'}") // rbn.common#L1082
        state.driverVersion = driverVersionAndTimeStamp() // rbn.common#L1083
        initializeVars(false) // rbn.common#L1084
        updateAqaraVersion() // rbn.common#L1085
        if (this.respondsTo('customcheckDriverVersion')) { customcheckDriverVersion(stateCopy) } // rbn.common#L1086
    } // rbn.common#L1087
    if (state.states == null) { state.states = [:] } ; if (state.lastRx == null) { state.lastRx = [:] } ; if (state.lastTx == null) { state.lastTx = [:] } ; if (state.stats  == null) { state.stats =  [:] } // rbn.common#L1088
} // rbn.common#L1089

String getModel() { // rbn.common#L1092
    try { // rbn.common#L1093

        String model = getHubVersion() // rbn.common#L1095
    } catch (ignore) { // rbn.common#L1096
        try { // rbn.common#L1097
            httpGet("http://${location.hub.localIP}:8080/api/hubitat.xml") { res -> // rbn.common#L1098
                model = res.data.device.modelName // rbn.common#L1099
                return model // rbn.common#L1100
            } // rbn.common#L1101
        } catch (ignore_again) { // rbn.common#L1102
            return '' // rbn.common#L1103
        } // rbn.common#L1104
    } // rbn.common#L1105
} // rbn.common#L1106

boolean isCompatible(Integer minLevel) { // rbn.common#L1109
    String model = getModel() // rbn.common#L1110
    String[] tokens = model.split('-') // rbn.common#L1111
    String revision = tokens.last() // rbn.common#L1112
    return (Integer.parseInt(revision) >= minLevel) // rbn.common#L1113
} // rbn.common#L1114

void deleteAllStatesAndJobs() { // rbn.common#L1116
    state.clear() // rbn.common#L1117
    unschedule() // rbn.common#L1118
    device.deleteCurrentState('*') // rbn.common#L1119
    device.deleteCurrentState('') // rbn.common#L1120

    log.info "${device.displayName} jobs and states cleared. HE hub is ${getHubVersion()}, version is ${location.hub.firmwareVersionString}" // rbn.common#L1122
} // rbn.common#L1123

void resetStatistics() { // rbn.common#L1125
    runIn(1, 'resetStats') // rbn.common#L1126
    sendInfoEvent('Statistics are reset. Refresh the web page') // rbn.common#L1127
} // rbn.common#L1128

void resetStats() { // rbn.common#L1131
    logDebug 'resetStats...' // rbn.common#L1132
    state.stats = [:] ; state.states = [:] ; state.lastRx = [:] ; state.lastTx = [:] ; state.health = [:] // rbn.common#L1133
    if (this.respondsTo('groupsLibVersion')) { state.zigbeeGroups = [:] } // rbn.common#L1134
    state.stats.rxCtr = 0 ; state.stats.txCtr = 0 // rbn.common#L1135
    state.states['isDigital'] = false ; state.states['isRefresh'] = false ; state.states['isPing'] = false // rbn.common#L1136
    state.health['offlineCtr'] = 0 ; state.health['checkCtr3'] = 0 // rbn.common#L1137
    if (this.respondsTo('customResetStats')) { customResetStats() } // rbn.common#L1138
    logInfo 'statistics reset!' // rbn.common#L1139
} // rbn.common#L1140

void initializeVars( boolean fullInit = false ) { // rbn.common#L1142
    logDebug "InitializeVars()... fullInit = ${fullInit}" // rbn.common#L1143
    if (fullInit == true ) { // rbn.common#L1144
        state.clear() // rbn.common#L1145
        unschedule() // rbn.common#L1146
        resetStats() // rbn.common#L1147
        if (this.respondsTo('setDeviceNameAndProfile')) { setDeviceNameAndProfile() } // rbn.common#L1148

        logInfo 'all states and scheduled jobs cleared!' // rbn.common#L1150
        state.driverVersion = driverVersionAndTimeStamp() // rbn.common#L1151
        logInfo "DEVICE_TYPE = ${DEVICE_TYPE}" // rbn.common#L1152
        state.deviceType = DEVICE_TYPE // rbn.common#L1153
        sendInfoEvent('Initialized') // rbn.common#L1154
    } // rbn.common#L1155

    if (state.stats == null)  { state.stats  = [:] } // rbn.common#L1157
    if (state.states == null) { state.states = [:] } // rbn.common#L1158
    if (state.lastRx == null) { state.lastRx = [:] } // rbn.common#L1159
    if (state.lastTx == null) { state.lastTx = [:] } // rbn.common#L1160
    if (state.health == null) { state.health = [:] } // rbn.common#L1161

    if (fullInit || settings?.txtEnable == null) { device.updateSetting('txtEnable', true) } // rbn.common#L1163
    if (fullInit || settings?.logEnable == null) { device.updateSetting('logEnable', DEFAULT_DEBUG_LOGGING ?: false) } // rbn.common#L1164
    if (fullInit || settings?.traceEnable == null) { device.updateSetting('traceEnable', false) } // rbn.common#L1165
    if (fullInit || settings?.advancedOptions == null) { device.updateSetting('advancedOptions', [value:false, type:'bool']) } // rbn.common#L1166
    if (fullInit || settings?.healthCheckMethod == null) { device.updateSetting('healthCheckMethod', [value: HealthcheckMethodOpts.defaultValue.toString(), type: 'enum']) } // rbn.common#L1167
    if (fullInit || settings?.healthCheckInterval == null) { device.updateSetting('healthCheckInterval', [value: HealthcheckIntervalOpts.defaultValue.toString(), type: 'enum']) } // rbn.common#L1168
    if (fullInit || settings?.ignoreDuplicatedZigbeeMessages == null) { device.updateSetting('ignoreDuplicatedZigbeeMessages', false) } // rbn.common#L1169
    if (fullInit || settings?.voltageToPercent == null) { device.updateSetting('voltageToPercent', false) } // rbn.common#L1170

    if (device.currentValue('healthStatus') == null) { sendHealthStatusEvent('unknown') } // rbn.common#L1172

    executeCustomHandler('batteryInitializeVars', fullInit) // rbn.common#L1175
    executeCustomHandler('motionInitializeVars', fullInit) // rbn.common#L1176
    executeCustomHandler('groupsInitializeVars', fullInit) // rbn.common#L1177
    executeCustomHandler('illuminanceInitializeVars', fullInit) // rbn.common#L1178
    executeCustomHandler('onOfInitializeVars', fullInit) // rbn.common#L1179
    executeCustomHandler('energyInitializeVars', fullInit) // rbn.common#L1180

    executeCustomHandler('deviceProfileInitializeVars', fullInit) // rbn.common#L1182
    executeCustomHandler('initEventsDeviceProfile', fullInit) // rbn.common#L1183

    executeCustomHandler('customInitializeVars', fullInit) // rbn.common#L1186
    executeCustomHandler('customCreateChildDevices', fullInit) // rbn.common#L1187
    executeCustomHandler('customInitEvents', fullInit) // rbn.common#L1188

    final String mm = device.getDataValue('model') // rbn.common#L1190
    if (mm != null) { logTrace " model = ${mm}" } // rbn.common#L1191
    else { logWarn ' Model not found, please re-pair the device!' } // rbn.common#L1192
    final String ep = device.getEndpointId() // rbn.common#L1193
    if ( ep  != null) { // rbn.common#L1194

        logTrace " destinationEP = ${ep}" // rbn.common#L1196
    } // rbn.common#L1197
    else { // rbn.common#L1198
        logWarn ' Destination End Point not found, please re-pair the device!' // rbn.common#L1199

    } // rbn.common#L1201
} // rbn.common#L1202

void setDestinationEP() { // rbn.common#L1205
    String ep = device.getEndpointId() // rbn.common#L1206
    if (ep != null && ep != 'F2') { state.destinationEP = ep ; logDebug "setDestinationEP() destinationEP = ${state.destinationEP}" } // rbn.common#L1207
    else { logWarn "setDestinationEP() Destination End Point not found or invalid(${ep}), activating the F2 bug patch!" ; state.destinationEP = '01' } // rbn.common#L1208
} // rbn.common#L1209

void logDebug(final String msg) { if (settings?.logEnable)   { log.debug "${device.displayName} " + msg } } // rbn.common#L1211
void logInfo(final String msg)  { if (settings?.txtEnable)   { log.info  "${device.displayName} " + msg } } // rbn.common#L1212
void logWarn(final String msg)  { if (settings?.logEnable)   { log.warn  "${device.displayName} " + msg } } // rbn.common#L1213
void logTrace(final String msg) { if (settings?.traceEnable) { log.trace "${device.displayName} " + msg } } // rbn.common#L1214
void logError(final String msg) { if (settings?.txtEnable)   { log.error "${device.displayName} " + msg } } // rbn.common#L1215

void getAllProperties() { // rbn.common#L1218
    log.trace 'Properties:' ; device.properties.each { it -> log.debug it } // rbn.common#L1219
    log.trace 'Settings:' ;  settings.each { it -> log.debug "${it.key} =  ${it.value}" } // rbn.common#L1220
} // rbn.common#L1221

void deleteAllSettings() { // rbn.common#L1224
    String preferencesDeleted = '' // rbn.common#L1225
    settings.each { it -> preferencesDeleted += "${it.key} (${it.value}), " ; device.removeSetting("${it.key}") } // rbn.common#L1226
    logDebug "Deleted settings: ${preferencesDeleted}" // rbn.common#L1227
    logInfo  'All settings (preferences) DELETED' // rbn.common#L1228
} // rbn.common#L1229

void deleteAllCurrentStates() { // rbn.common#L1232
    String attributesDeleted = '' // rbn.common#L1233
    device.properties.supportedAttributes.each { it -> attributesDeleted += "${it}, " ; device.deleteCurrentState("$it") } // rbn.common#L1234
    logDebug "Deleted attributes: ${attributesDeleted}" ; logInfo 'All current states (attributes) DELETED' // rbn.common#L1235
} // rbn.common#L1236

void deleteAllStates() { // rbn.common#L1239
    String stateDeleted = '' // rbn.common#L1240
    state.each { it -> stateDeleted += "${it.key}, " } // rbn.common#L1241
    state.clear() // rbn.common#L1242
    logDebug "Deleted states: ${stateDeleted}" ; logInfo 'All States DELETED' // rbn.common#L1243
} // rbn.common#L1244

void deleteAllScheduledJobs() { // rbn.common#L1246
    unschedule() ; logInfo 'All scheduled jobs DELETED' // rbn.common#L1247
} // rbn.common#L1248

void deleteAllChildDevices() { // rbn.common#L1250
    getChildDevices().each { child -> log.info "${device.displayName} Deleting ${child.deviceNetworkId}" ; deleteChildDevice(child.deviceNetworkId) } // rbn.common#L1251
    sendInfoEvent 'All child devices DELETED' // rbn.common#L1252
} // rbn.common#L1253

void testParse(String par) { // rbn.common#L1255

    log.trace '------------------------------------------------------' // rbn.common#L1257
    log.warn "testParse - <b>START</b> (${par})" // rbn.common#L1258
    parse(par) // rbn.common#L1259
    log.warn "testParse -   <b>END</b> (${par})" // rbn.common#L1260
    log.trace '------------------------------------------------------' // rbn.common#L1261
} // rbn.common#L1262

Object testJob() { // rbn.common#L1264
    log.warn 'test job executed' // rbn.common#L1265
} // rbn.common#L1266

String getCron(int timeInSeconds) { // rbn.common#L1272

    final Random rnd = new Random() // rbn.common#L1275
    int minutes = (timeInSeconds / 60 ) as int // rbn.common#L1276
    int  hours = (minutes / 60 ) as int // rbn.common#L1277
    if (hours > 23) { hours = 23 } // rbn.common#L1278
    String cron // rbn.common#L1279
    if (timeInSeconds < 60) { cron = "*/$timeInSeconds * * * * ? *" } // rbn.common#L1280
    else { // rbn.common#L1281
        if (minutes < 60) {   cron = "${rnd.nextInt(59)} ${rnd.nextInt(9)}/$minutes * ? * *" } // rbn.common#L1282
        else {                cron = "${rnd.nextInt(59)} ${rnd.nextInt(59)} */$hours ? * *"  } // rbn.common#L1283
    } // rbn.common#L1284
    return cron // rbn.common#L1285
} // rbn.common#L1286

String formatUptime() { // rbn.common#L1289
    return formatTime(location.hub.uptime) // rbn.common#L1290
} // rbn.common#L1291

String formatTime(int timeInSeconds) { // rbn.common#L1293
    if (timeInSeconds == null) { return UNKNOWN } // rbn.common#L1294
    int days = (timeInSeconds / 86400).toInteger() // rbn.common#L1295
    int hours = ((timeInSeconds % 86400) / 3600).toInteger() // rbn.common#L1296
    int minutes = ((timeInSeconds % 3600) / 60).toInteger() // rbn.common#L1297
    int seconds = (timeInSeconds % 60).toInteger() // rbn.common#L1298
    return "${days}d ${hours}h ${minutes}m ${seconds}s" // rbn.common#L1299
} // rbn.common#L1300

boolean isAqara() { return device.getDataValue('model')?.startsWith('lumi') ?: false } // rbn.common#L1302

void updateAqaraVersion() { // rbn.common#L1304
    if (!isAqara()) { logTrace 'not Aqara' ; return } // rbn.common#L1305
    String application = device.getDataValue('application') // rbn.common#L1306
    if (application != null) { // rbn.common#L1307
        String str = '0.0.0_' + String.format('%04d', zigbee.convertHexToInt(application.take(2))) // rbn.common#L1308
        if (device.getDataValue('aqaraVersion') != str) { // rbn.common#L1309
            device.updateDataValue('aqaraVersion', str) // rbn.common#L1310
            logInfo "aqaraVersion set to $str" // rbn.common#L1311
        } // rbn.common#L1312
    } // rbn.common#L1313
} // rbn.common#L1314

String unix2formattedDate(Long unixTime) { // rbn.common#L1316
    try { // rbn.common#L1317
        if (unixTime == null) { return null } // rbn.common#L1318

        Date date = new Date(unixTime.toLong()) // rbn.common#L1320
        return date.format('yyyy-MM-dd HH:mm:ss.SSS', location.timeZone) // rbn.common#L1321
    } catch (e) { // rbn.common#L1322
        logDebug "Error formatting date: ${e.message}. Returning current time instead." // rbn.common#L1323
        return new Date().format('yyyy-MM-dd HH:mm:ss.SSS', location.timeZone) // rbn.common#L1324
    } // rbn.common#L1325
} // rbn.common#L1326

Long formattedDate2unix(String formattedDate) { // rbn.common#L1328
    try { // rbn.common#L1329
        if (formattedDate == null) { return null } // rbn.common#L1330
        Date date = Date.parse('yyyy-MM-dd HH:mm:ss.SSS', formattedDate) // rbn.common#L1331
        return date.getTime() // rbn.common#L1332
    } catch (e) { // rbn.common#L1333
        logDebug "Error parsing formatted date: ${formattedDate}. Returning current time instead." // rbn.common#L1334
        return now() // rbn.common#L1335
    } // rbn.common#L1336
} // rbn.common#L1337

static String timeToHMS(final int time) { // rbn.common#L1339
    int hours = (time / 3600) as int // rbn.common#L1340
    int minutes = ((time % 3600) / 60) as int // rbn.common#L1341
    int seconds = time % 60 // rbn.common#L1342
    return "${hours}h ${minutes}m ${seconds}s" // rbn.common#L1343
} // rbn.common#L1344
// ~~~~~ end include rbn.common ~~~~~

// ~~~~~ start include rbn.switch ~~~~~
library( // rbn.switch#L2
    base: 'driver', author: 'Krassimir Kossev', category: 'zigbee', description: 'Zigbee OnOff Cluster Library', name: 'switch', namespace: 'rbn', // rbn.switch#L3
    importUrl: '', documentationLink: '', // rbn.switch#L4
    version: '3.2.4' // rbn.switch#L5
) // rbn.switch#L6
/*
 *  Zigbee OnOff Cluster Library
 *
 *  Licensed Virtual the Apache License, Version 2.0 (the "License"); you may not use this file except
 *  in compliance with the License. You may obtain a copy of the License at:
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software distributed under the License is distributed
 *  on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License
 *  for the specific language governing permissions and limitations under the License.
 *
 *  Forked from https://github.com/kkossev/Hubitat (Libraries/onOffLib.groovy) at commit 0bf47407.
 *  Modified for the rbn namespace: Tuya 0xEF00 switch branch removed from on()/off(); identity.
 *  Changelog: https://github.com/jmuchovej/homelab/blob/main/hubitat/libraries/switch.groovy#L22-L28
*/

static String onOffLibVersion()   { '3.2.4' } // rbn.switch#L31
static String onOffLibStamp() { '2026/08/23 4:27 PM' } // rbn.switch#L32

@Field static final Boolean _THREE_STATE = true // rbn.switch#L34

metadata { // rbn.switch#L36
    capability 'Actuator' // rbn.switch#L37
    capability 'Switch' // rbn.switch#L38
    if (_THREE_STATE == true) { // rbn.switch#L39
        attribute 'switch', 'enum', SwitchThreeStateOpts.options.values() as List<String> // rbn.switch#L40
    } // rbn.switch#L41

    preferences { // rbn.switch#L43
        if (settings?.advancedOptions == true && device != null && !(DEVICE_TYPE in ['Device', 'Thermostat'])) { // rbn.switch#L44
            input(name: 'ignoreDuplicated', type: 'bool', title: '<b>Ignore Duplicated Switch Events</b>', description: 'Some switches and plugs send periodically the switch status as a heart-beet ', defaultValue: true) // rbn.switch#L45
            input(name: 'alwaysOn', type: 'bool', title: '<b>Always On</b>', description: 'Disable switching off plugs and switches that must stay always On', defaultValue: false) // rbn.switch#L46
            if (_THREE_STATE == true) { // rbn.switch#L47
                input name: 'threeStateEnable', type: 'bool', title: '<b>Enable three-states events</b>', description: 'Experimental multi-state switch events', defaultValue: false // rbn.switch#L48
            } // rbn.switch#L49
        } // rbn.switch#L50
    } // rbn.switch#L51
} // rbn.switch#L52

@Field static final Map SwitchThreeStateOpts = [ // rbn.switch#L54
    defaultValue: 0, options: [0: 'off', 1: 'on', 2: 'switching_off', 3: 'switching_on', 4: 'switch_failure'] // rbn.switch#L55
] // rbn.switch#L56

@Field static final Map powerOnBehaviourOptions = [ // rbn.switch#L58
    '0': 'switch off', '1': 'switch on', '2': 'switch last state' // rbn.switch#L59
] // rbn.switch#L60

@Field static final Map switchTypeOptions = [ // rbn.switch#L62
    '0': 'toggle', '1': 'state', '2': 'momentary' // rbn.switch#L63
] // rbn.switch#L64

private boolean isCircuitBreaker()      { device.getDataValue('manufacturer') in ['_TZ3000_ky0fq4ho'] } // rbn.switch#L66

void standardParseOnOffCluster(final Map descMap) { // rbn.switch#L73

    if (descMap.attrId == '0000') { // rbn.switch#L79
        if (descMap.value == null || descMap.value == 'FFFF') { logDebug "parseOnOffCluster: invalid value: ${descMap.value}"; return } // rbn.switch#L80
        int rawValue = hexStrToUnsignedInt(descMap.value) // rbn.switch#L81
        sendSwitchEvent(rawValue) // rbn.switch#L82
    } // rbn.switch#L83
    else if (descMap.attrId in ['4000', '4001', '4002', '4004', '8000', '8001', '8002', '8003']) { // rbn.switch#L84
        parseOnOffAttributes(descMap) // rbn.switch#L85
    } // rbn.switch#L86
    else { // rbn.switch#L87
        if (descMap.attrId != null) { logWarn "standardParseOnOffCluster: unprocessed attrId ${descMap.attrId}"  } // rbn.switch#L88
        else { logDebug "standardParseOnOffCluster: skipped processing OnOff cluster (attrId is ${descMap.attrId})" } // rbn.switch#L89
    } // rbn.switch#L90
} // rbn.switch#L91

void toggleX() { // rbn.switch#L93
    String descriptionText = 'central button switch is ' // rbn.switch#L94
    String state = '' // rbn.switch#L95
    if ((device.currentState('switch')?.value ?: 'n/a') == 'off') { // rbn.switch#L96
        state = 'on' // rbn.switch#L97
    } // rbn.switch#L98
    else { // rbn.switch#L99
        state = 'off' // rbn.switch#L100
    } // rbn.switch#L101
    descriptionText += state // rbn.switch#L102
    sendEvent(name: 'switch', value: state, descriptionText: descriptionText, type: 'physical', isStateChange: true) // rbn.switch#L103
    logInfo "${descriptionText}" // rbn.switch#L104
} // rbn.switch#L105

void off() { // rbn.switch#L107
    if (this.respondsTo('customOff')) { customOff() ; return  } // rbn.switch#L108
    if ((settings?.alwaysOn ?: false) == true) { logWarn "AlwaysOn option for ${device.displayName} is enabled , the command to switch it OFF is ignored!" ; return } // rbn.switch#L109
    List<String> cmds = (settings?.inverceSwitch == null || settings?.inverceSwitch == false) ?  zigbee.off()  : zigbee.on() // rbn.switch#L110

    String currentState = device.currentState('switch')?.value ?: 'n/a' // rbn.switch#L112
    logDebug "off() currentState=${currentState}" // rbn.switch#L113
    if (_THREE_STATE == true && settings?.threeStateEnable == true) { // rbn.switch#L114
        if (currentState == 'off') { // rbn.switch#L115
            runIn(1, 'refresh',  [overwrite: true]) // rbn.switch#L116
        } // rbn.switch#L117
        String value = SwitchThreeStateOpts.options[2] // rbn.switch#L118
        String descriptionText = "${value}" // rbn.switch#L119
        if (logEnable) { descriptionText += ' (2)' } // rbn.switch#L120
        sendEvent(name: 'switch', value: value, descriptionText: descriptionText, type: 'digital', isStateChange: true) // rbn.switch#L121
        logInfo "${descriptionText}" // rbn.switch#L122
    } // rbn.switch#L123
    state.states['isDigital'] = true // rbn.switch#L124
    runInMillis(DIGITAL_TIMER, clearIsDigital, [overwrite: true]) // rbn.switch#L125
    sendZigbeeCommands(cmds) // rbn.switch#L126
} // rbn.switch#L127

void on() { // rbn.switch#L129
    if (this.respondsTo('customOn')) { customOn() ; return } // rbn.switch#L130
    List<String> cmds = (settings?.inverceSwitch == null || settings?.inverceSwitch == false) ?  zigbee.on()  : zigbee.off() // rbn.switch#L131
    String currentState = device.currentState('switch')?.value ?: 'n/a' // rbn.switch#L132
    logDebug "on() currentState=${currentState}" // rbn.switch#L133
    if (_THREE_STATE == true && settings?.threeStateEnable == true) { // rbn.switch#L134
        if ((device.currentState('switch')?.value ?: 'n/a') == 'on') { // rbn.switch#L135
            runIn(1, 'refresh',  [overwrite: true]) // rbn.switch#L136
        } // rbn.switch#L137
        String value = SwitchThreeStateOpts.options[3] // rbn.switch#L138
        String descriptionText = "${value}" // rbn.switch#L139
        if (logEnable) { descriptionText += ' (2)' } // rbn.switch#L140
        sendEvent(name: 'switch', value: value, descriptionText: descriptionText, type: 'digital', isStateChange: true) // rbn.switch#L141
        logInfo "${descriptionText}" // rbn.switch#L142
    } // rbn.switch#L143
    state.states['isDigital'] = true // rbn.switch#L144
    runInMillis(DIGITAL_TIMER, clearIsDigital, [overwrite: true]) // rbn.switch#L145
    sendZigbeeCommands(cmds) // rbn.switch#L146
} // rbn.switch#L147

void sendSwitchEvent(int switchValuePar) { // rbn.switch#L149
    int switchValue = safeToInt(switchValuePar) // rbn.switch#L150
    if (settings?.inverceSwitch != null && settings?.inverceSwitch == true) { // rbn.switch#L151
        switchValue = (switchValue == 0x00) ? 0x01 : 0x00 // rbn.switch#L152
    } // rbn.switch#L153
    String value = (switchValue == null) ? 'unknown' : (switchValue == 0x00) ? 'off' : (switchValue == 0x01) ? 'on' : 'unknown' // rbn.switch#L154
    Map map = [:] // rbn.switch#L155
    boolean isRefresh = state.states['isRefresh'] ?: false // rbn.switch#L156
    boolean debounce = state.states['debounce'] ?: false // rbn.switch#L157
    String lastSwitch = state.states['lastSwitch'] ?: 'unknown' // rbn.switch#L158
    if (value == lastSwitch && (debounce || (settings.ignoreDuplicated ?: false)) && !isRefresh) { // rbn.switch#L159
        logDebug "Ignored duplicated switch event ${value}" // rbn.switch#L160
        runInMillis(DEBOUNCING_TIMER, switchDebouncingClear, [overwrite: true]) // rbn.switch#L161
        return // rbn.switch#L162
    } // rbn.switch#L163
    logTrace "value=${value}  lastSwitch=${state.states['lastSwitch']}" // rbn.switch#L164
    boolean isDigital = state.states['isDigital'] ?: false // rbn.switch#L165
    map.type = isDigital ? 'digital' : 'physical' // rbn.switch#L166
    if (lastSwitch != value) { // rbn.switch#L167
        logDebug "switch state changed from <b>${lastSwitch}</b> to <b>${value}</b>" // rbn.switch#L168
        state.states['debounce'] = true // rbn.switch#L169
        state.states['lastSwitch'] = value // rbn.switch#L170
        runInMillis(DEBOUNCING_TIMER, switchDebouncingClear, [overwrite: true]) // rbn.switch#L171
    } else { // rbn.switch#L172
        state.states['debounce'] = true // rbn.switch#L173
        runInMillis(DEBOUNCING_TIMER, switchDebouncingClear, [overwrite: true]) // rbn.switch#L174
    } // rbn.switch#L175
    map.name = 'switch' // rbn.switch#L176
    map.value = value // rbn.switch#L177
    if (isRefresh) { // rbn.switch#L178
        map.descriptionText = "${device.displayName} is ${value} [Refresh]" // rbn.switch#L179
        map.isStateChange = true // rbn.switch#L180
    } else { // rbn.switch#L181
        map.descriptionText = "${device.displayName} is ${value} [${map.type}]" // rbn.switch#L182
    } // rbn.switch#L183
    logInfo "${map.descriptionText}" // rbn.switch#L184
    sendEvent(map) // rbn.switch#L185
    if (this.respondsTo('customSwitchEventPostProcesing')) { // rbn.switch#L186
        customSwitchEventPostProcesing(map) // rbn.switch#L187
    } // rbn.switch#L188
} // rbn.switch#L189

void parseOnOffAttributes(final Map it) { // rbn.switch#L191
    logDebug "OnOff attribute ${it.attrId} cluster ${it.cluster } reported: value=${it.value}" // rbn.switch#L192

    String mode // rbn.switch#L194
    String attrName // rbn.switch#L195
    if (it.value == null) { // rbn.switch#L196
        logDebug "OnOff attribute ${it.attrId} cluster ${it.cluster } skipping NULL value status=${it.status}" // rbn.switch#L197
        return // rbn.switch#L198
    } // rbn.switch#L199
    int value = zigbee.convertHexToInt(it.value) // rbn.switch#L200
    switch (it.attrId) { // rbn.switch#L201
        case '4000' : // rbn.switch#L202
            attrName = 'Global Scene Control' // rbn.switch#L203
            mode = value == 0 ? 'off' : value == 1 ? 'on' : null // rbn.switch#L204
            break // rbn.switch#L205
        case '4001' : // rbn.switch#L206
            attrName = 'On Time' // rbn.switch#L207
            mode = value // rbn.switch#L208
            break // rbn.switch#L209
        case '4002' : // rbn.switch#L210
            attrName = 'Off Wait Time' // rbn.switch#L211
            mode = value // rbn.switch#L212
            break // rbn.switch#L213
        case '4003' : // rbn.switch#L214
            attrName = 'Power On State' // rbn.switch#L215
            mode = value == 0 ? 'off' : value == 1 ? 'on' : value == 2 ?  'Last state' : 'UNKNOWN' // rbn.switch#L216
            break // rbn.switch#L217
        case '8000' : // rbn.switch#L218
            attrName = 'Child Lock' // rbn.switch#L219
            mode = value == 0 ? 'off' : 'on' // rbn.switch#L220
            break // rbn.switch#L221
        case '8001' : // rbn.switch#L222
            attrName = 'LED mode' // rbn.switch#L223
            if (isCircuitBreaker()) { // rbn.switch#L224
                mode = value == 0 ? 'Always Green' : value == 1 ? 'Red when On; Green when Off' : value == 2 ? 'Green when On; Red when Off' : value == 3 ? 'Always Red' : null // rbn.switch#L225
            } // rbn.switch#L226
            else { // rbn.switch#L227
                mode = value == 0 ? 'Disabled' : value == 1 ? 'Lit when On' : value == 2 ? 'Lit when Off' : value == 3 ? 'Freeze' : null // rbn.switch#L228
            } // rbn.switch#L229
            break // rbn.switch#L230
        case '8002' : // rbn.switch#L231
            attrName = 'Power On State' // rbn.switch#L232
            mode = value == 0 ? 'off' : value == 1 ? 'on' : value == 2 ?  'Last state' : null // rbn.switch#L233
            break // rbn.switch#L234
        case '8003' : // rbn.switch#L235
            attrName = 'Over current alarm' // rbn.switch#L236
            mode = value == 0 ? 'Over Current OK' : value == 1 ? 'Over Current Alarm' : null // rbn.switch#L237
            break // rbn.switch#L238
        default : // rbn.switch#L239
            logWarn "Unprocessed Tuya OnOff attribute ${it.attrId} cluster ${it.cluster } reported: value=${it.value}" // rbn.switch#L240
            return // rbn.switch#L241
    } // rbn.switch#L242
    if (settings?.logEnable) { logInfo "${attrName} is ${mode}" } // rbn.switch#L243
} // rbn.switch#L244

List<String> onOffRefresh() { // rbn.switch#L246
    logDebug 'onOffRefresh()' // rbn.switch#L247
    List<String> cmds = zigbee.readAttribute(0x0006, 0x0000, [:], delay = 100) // rbn.switch#L248
    return cmds // rbn.switch#L249
} // rbn.switch#L250

void onOfInitializeVars( boolean fullInit = false ) { // rbn.switch#L252
    logDebug "onOfInitializeVars()... fullInit = ${fullInit}" // rbn.switch#L253
    if (fullInit || settings?.ignoreDuplicated == null) { device.updateSetting('ignoreDuplicated', true) } // rbn.switch#L254
    if (fullInit || settings?.alwaysOn == null) { device.updateSetting('alwaysOn', false) } // rbn.switch#L255
    if ((fullInit || settings?.threeStateEnable == null) && _THREE_STATE == true) { device.updateSetting('threeStateEnable', false) } // rbn.switch#L256
} // rbn.switch#L257
// ~~~~~ end include rbn.switch ~~~~~

// ~~~~~ start include rbn.level ~~~~~
library( // rbn.level#L2
    base: 'driver', author: 'Krassimir Kossev', category: 'zigbee', description: 'Zigbee Level Library', name: 'level', namespace: 'rbn', // rbn.level#L3
    importUrl: '', documentationLink: '', // rbn.level#L4
    version: '3.2.0' // rbn.level#L5
) // rbn.level#L6
/*
 *  Zigbee Level Library
 *
 *  Licensed Virtual the Apache License, Version 2.0 (the "License"); you may not use this file except
 *  in compliance with the License. You may obtain a copy of the License at:
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software distributed under the License is distributed
 *  on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License
 *  for the specific language governing permissions and limitations under the License.
 *
 *  Forked from https://github.com/kkossev/Hubitat (Libraries/levelLib.groovy) at commit 0bf47407.
 *  Modified for the rbn namespace: identity changes only.
 *  Changelog: https://github.com/jmuchovej/homelab/blob/main/hubitat/libraries/level.groovy#L22-L25
*/

static String levelLibVersion()   { '3.2.0' } // rbn.level#L28
static String levelLibStamp() { '2024/05/28 12:33 PM' } // rbn.level#L29

metadata { // rbn.level#L31
    capability 'Switch' // rbn.level#L32
    capability 'Switch Level' // rbn.level#L33
    capability 'ChangeLevel' // rbn.level#L34

    preferences { // rbn.level#L37
        if (device != null && DEVICE_TYPE != 'Device') { // rbn.level#L38
            input name: 'levelUpTransition', type: 'enum', title: '<b>Dim up transition length</b>', options: TransitionOpts.options, defaultValue: TransitionOpts.defaultValue, required: true, description: '<i>Changes the speed the light dims up. Increasing the value slows down the transition.</i>' // rbn.level#L39
            input name: 'levelDownTransition', type: 'enum', title: '<b>Dim down transition length</b>', options: TransitionOpts.options, defaultValue: TransitionOpts.defaultValue, required: true, description: '<i>Changes the speed the light dims down. Increasing the value slows down the transition.</i>' // rbn.level#L40
            input name: 'levelChangeRate', type: 'enum', title: '<b>Level change rate</b>', options: LevelRateOpts.options, defaultValue: LevelRateOpts.defaultValue, required: true, description: '<i>Changes the speed that the light changes when using <b>start level change</b> until <b>stop level change</b> is sent.</i>' // rbn.level#L41
        } // rbn.level#L42
    } // rbn.level#L43
} // rbn.level#L44

import groovy.transform.Field // rbn.level#L46

@Field static final Map TransitionOpts = [ // rbn.level#L48
    defaultValue: 0x0004, // rbn.level#L49
    options: [ // rbn.level#L50
        0x0000: 'No Delay', // rbn.level#L51
        0x0002: '200ms', // rbn.level#L52
        0x0004: '400ms', // rbn.level#L53
        0x000A: '1s', // rbn.level#L54
        0x000F: '1.5s', // rbn.level#L55
        0x0014: '2s', // rbn.level#L56
        0x001E: '3s', // rbn.level#L57
        0x0028: '4s', // rbn.level#L58
        0x0032: '5s', // rbn.level#L59
        0x0064: '10s' // rbn.level#L60
    ] // rbn.level#L61
] // rbn.level#L62

@Field static final Map LevelRateOpts = [ // rbn.level#L64
    defaultValue: 0x64, // rbn.level#L65
    options: [ 0xFF: 'Device Default', 0x16: 'Very Slow', 0x32: 'Slow', 0x64: 'Medium', 0x96: 'Medium Fast', 0xC8: 'Fast' ] // rbn.level#L66
] // rbn.level#L67

void standardParseLevelControlCluster(final Map descMap) { // rbn.level#L74
    logDebug "standardParseLevelControlCluster: 0x${descMap.value}" // rbn.level#L75
    if (descMap.attrId == '0000') { // rbn.level#L76
        if (descMap.value == null || descMap.value == 'FFFF') { logDebug "standardParseLevelControlCluster: invalid value: ${descMap.value}"; return } // rbn.level#L77
        final long rawValue = hexStrToUnsignedInt(descMap.value) // rbn.level#L78

        int scaledValue = ((rawValue as double) / 2.55F + 0.5) as int // rbn.level#L80
        sendLevelControlEvent(scaledValue) // rbn.level#L81
    } // rbn.level#L82
    else { // rbn.level#L83
        logWarn "standardParseLevelControlCluster: unprocessed LevelControl attribute ${descMap.attrId}" // rbn.level#L84
    } // rbn.level#L85
} // rbn.level#L86

void sendLevelControlEvent(final int rawValue) { // rbn.level#L88
    int value = rawValue as int // rbn.level#L89
    if (value < 0) { value = 0 } // rbn.level#L90
    if (value > 100) { value = 100 } // rbn.level#L91
    Map map = [:] // rbn.level#L92

    boolean isDigital = state.states['isDigital'] // rbn.level#L94
    map.type = isDigital == true ? 'digital' : 'physical' // rbn.level#L95

    map.name = 'level' // rbn.level#L97
    map.value = value // rbn.level#L98
    boolean isRefresh = state.states['isRefresh'] ?: false // rbn.level#L99
    if (isRefresh == true) { // rbn.level#L100
        map.descriptionText = "${device.displayName} is ${value} [Refresh]" // rbn.level#L101
        map.isStateChange = true // rbn.level#L102
    } // rbn.level#L103
    else { // rbn.level#L104
        map.descriptionText = "${device.displayName} was set ${value} [${map.type}]" // rbn.level#L105
    } // rbn.level#L106
    logInfo "${map.descriptionText}" // rbn.level#L107
    sendEvent(map) // rbn.level#L108
    clearIsDigital() // rbn.level#L109
} // rbn.level#L110

void setLevel(final BigDecimal value, final BigDecimal transitionTime = null) { // rbn.level#L118
    logInfo "setLevel (${value}, ${transitionTime})" // rbn.level#L119

    setLevelBulb(value.intValue(), transitionTime ? transitionTime.intValue() : null) // rbn.level#L128
    return // rbn.level#L129

} // rbn.level#L136

void setLevelBulb(value, rate=null) { // rbn.level#L139
    logDebug "setLevelBulb: $value, $rate" // rbn.level#L140

    state.pendingLevelChange = value // rbn.level#L142
    if (state.cmds == null) { // rbn.level#L143
        state.cmds = [] // rbn.level#L144
    } // rbn.level#L145
    if (rate == null) { // rbn.level#L146
        state.cmds += zigbee.setLevel(value) // rbn.level#L147
    } else { // rbn.level#L148
        state.cmds += zigbee.setLevel(value, rate * 10) // rbn.level#L149
    } // rbn.level#L150

    unschedule(sendLevelZigbeeCommandsDelayed) // rbn.level#L152
    runInMillis(100, sendLevelZigbeeCommandsDelayed) // rbn.level#L153
} // rbn.level#L154

void sendLevelZigbeeCommandsDelayed() { // rbn.level#L156
    List cmds = state.cmds // rbn.level#L157
    if (cmds != null) { // rbn.level#L158
        state.cmds = [] // rbn.level#L159
        sendZigbeeCommands(cmds) // rbn.level#L160
    } // rbn.level#L161
} // rbn.level#L162

private List<String> setLevelPrivate(final BigDecimal value, final int rate = 0, final int delay = 0, final Boolean levelPreset = false) { // rbn.level#L170
    List<String> cmds = [] // rbn.level#L171
    final Integer level = constrain(value) // rbn.level#L172

    if (device.currentValue('switch') == 'off' && level > 0 && levelPreset == false) { // rbn.level#L176

        cmds += zigbee.command(zigbee.LEVEL_CONTROL_CLUSTER, 0x00, [destEndpoint:safeToInt(getDestinationEP())], delay, "00 0000 ${PRE_STAGING_OPTION}") // rbn.level#L178
    } // rbn.level#L179

    int duration = 10 // rbn.level#L186
    String endpointId = '01' // rbn.level#L187
    cmds +=  ["he cmd 0x${device.deviceNetworkId} 0x${endpointId} 0x0008 4 { 0x${intTo8bitUnsignedHex(level)} 0x${intTo16bitUnsignedHex(duration)} }",] // rbn.level#L188

    return cmds // rbn.level#L190
} // rbn.level#L191

private Integer getLevelTransitionRate(final Integer desiredLevel, final Integer transitionTime = null) { // rbn.level#L200
    int rate = 0 // rbn.level#L201
    final Boolean isOn = device.currentValue('switch') == 'on' // rbn.level#L202
    Integer currentLevel = (device.currentValue('level') as Integer) ?: 0 // rbn.level#L203
    if (!isOn) { // rbn.level#L204
        currentLevel = 0 // rbn.level#L205
    } // rbn.level#L206

    if (transitionTime > 0) { // rbn.level#L208

        rate = transitionTime * 10 // rbn.level#L210
    } else { // rbn.level#L211

        if (((settings.levelUpTransition ?: 0) as Integer) > 0 && currentLevel < desiredLevel) { // rbn.level#L213

            rate = settings.levelUpTransition.toInteger() // rbn.level#L215
        } // rbn.level#L216

        else if (((settings.levelDownTransition ?: 0) as Integer) > 0 && currentLevel > desiredLevel) { // rbn.level#L218

            rate = settings.levelDownTransition.toInteger() // rbn.level#L220
        } // rbn.level#L221
    } // rbn.level#L222
    logDebug "using level transition rate ${rate}" // rbn.level#L223
    return rate // rbn.level#L224
} // rbn.level#L225

List<String> startLevelChange(String direction) { // rbn.level#L227
    if (settings.txtEnable) { log.info "startLevelChange (${direction})" } // rbn.level#L228
    String upDown = direction == 'down' ? '01' : '00' // rbn.level#L229
    String rateHex = intToHexStr(settings.levelChangeRate as Integer) // rbn.level#L230
    scheduleCommandTimeoutCheck() // rbn.level#L231
    return zigbee.command(zigbee.LEVEL_CONTROL_CLUSTER, 0x05, [:], 0, "${upDown} ${rateHex}") // rbn.level#L232
} // rbn.level#L233

List<String> stopLevelChange() { // rbn.level#L235
    if (settings.txtEnable) { log.info 'stopLevelChange' } // rbn.level#L236
    scheduleCommandTimeoutCheck() // rbn.level#L237
    return zigbee.command(zigbee.LEVEL_CONTROL_CLUSTER, 0x03, [:], 0) + // rbn.level#L238
        ifPolling { zigbee.levelRefresh(0) + zigbee.onOffRefresh(0) } // rbn.level#L239
} // rbn.level#L240

@Field static final int POLL_DELAY_MS = 1000 // rbn.level#L243

@Field static final String PRE_STAGING_OPTION = '01 01' // rbn.level#L245

private List<String> ifPolling(final int delayMs = 0, final Closure commands) { // rbn.level#L254
    if (state.reportingEnabled == false) { // rbn.level#L255
        final int value = Math.max(delayMs, POLL_DELAY_MS) // rbn.level#L256
        return ["delay ${value}"] + (commands() as List<String>) as List<String> // rbn.level#L257
    } // rbn.level#L258
    return [] // rbn.level#L259
} // rbn.level#L260

private static BigDecimal constrain(final BigDecimal value, final BigDecimal min = 0, final BigDecimal max = 100, final BigDecimal nullValue = 0) { // rbn.level#L269
    if (min == null || max == null) { // rbn.level#L270
        return value // rbn.level#L271
    } // rbn.level#L272
    return value != null ? max.min(value.max(min)) : nullValue // rbn.level#L273
} // rbn.level#L274

private static Integer constrain(final Object value, final Integer min = 0, final Integer max = 100, final Integer nullValue = 0) { // rbn.level#L283
    if (min == null || max == null) { // rbn.level#L284
        return value as Integer // rbn.level#L285
    } // rbn.level#L286
    return value != null ? Math.min(Math.max(value as Integer, min) as Integer, max) : nullValue // rbn.level#L287
} // rbn.level#L288

void updatedLevel() { // rbn.level#L290
    logDebug "updatedLevel: ${device.currentValue('level')}" // rbn.level#L291
} // rbn.level#L292

List<String> levelRefresh() { // rbn.level#L294
    List<String> cmds = zigbee.onOffRefresh(100) + zigbee.levelRefresh(101) // rbn.level#L295
    return cmds // rbn.level#L296
} // rbn.level#L297
// ~~~~~ end include rbn.level ~~~~~

// ~~~~~ start include rbn.color ~~~~~
library( // rbn.color#L2
    base: 'driver', author: 'Krassimir Kossev', category: 'zigbee', description: 'Color Control Library', name: 'color', namespace: 'rbn', // rbn.color#L3
    importUrl: '', documentationLink: '', // rbn.color#L4
    version: '3.2.0' // rbn.color#L5
) // rbn.color#L6
/*
 *  Color Temperature Library
 *
 *  Licensed Virtual the Apache License, Version 2.0 (the "License"); you may not use this file except
 *  in compliance with the License. You may obtain a copy of the License at:
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software distributed under the License is distributed
 *  on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License
 *  for the specific language governing permissions and limitations under the License.
 *
 *  Credits: Ivar Holand for 'IKEA Tradfri RGBW Light HE v2' driver code
 *
 *  Forked from https://github.com/kkossev/Hubitat (Libraries/ctLib.groovy and Libraries/rgbLib.groovy) at commit 0bf47407.
 *  Modified for the rbn namespace: identity; the two upstream libraries merged into one; standardParseColorControlCluster()
 *  takes the dispatcher's one argument and handles one attribute per call (parseAttributeList/parseHex4le/the raw-string
 *  path removed) and parses hue/saturation (0x0000/0x0001), colour temperature (0x0007) and colour mode (0x0008) besides
 *  X/Y; setColorTemperature() sends Move to Color Temperature (0x0A) in mireds, clamped to the device's 0x400B/0x400C
 *  range, instead of imitating white with a colour (WHITE_HUE/MAX_WHITE_SATURATION/MIN_/MAX_COLOR_TEMP and the "CT if
 *  hue is 8" branch removed); setColor() sends Move to Hue and Saturation (0x06) instead of Move to Color (0x07);
 *  colorRefresh()/colorConfig() replace colorControlRefresh()/colorControlConfig() (XY only); setColor() and
 *  setColorTemperature() set colorMode from the command sent and read 0x0008 back, since a device may refuse to report it; removed: the commented-out
 *  startLevelChange/stopLevelChange, the varargs min/max (List.min()/max() instead), colorRgb2Xy/colorGammaAdjust/
 *  iTo8bitHex (no caller left), the Aqara 0xFCC0 reads in refreshRGB(), the undefined refreshBulb() call in
 *  configureRGB(), initializeRGB(), testT(); configureRGB() configures on/off and level reporting through
 *  zigbee.configureReporting(), since the hub's zigbee.levelConfig() takes no (min, max, change) arguments; the level and
 *  colour commands carry a 200 ms delay instead of zigbee.setLevel()/zigbee.command()'s 2 s, so a colour sent with a level
 *  lands with it; setGenericName() names saturation 0 'White'.
 *  Changelog: https://github.com/jmuchovej/homelab/blob/main/hubitat/libraries/color.groovy#L37-L39
*/

static String colorLibVersion()   { '3.2.0' } // rbn.color#L42
static String colorLibStamp() { '2026/12/15 2:30 PM' } // rbn.color#L43

import hubitat.helper.ColorUtils // rbn.color#L45

metadata { // rbn.color#L47
    capability 'Actuator' // rbn.color#L48
    capability 'Color Control' // rbn.color#L49
    capability 'Color Temperature' // rbn.color#L50
    capability 'ColorMode' // rbn.color#L51
    capability 'Switch' // rbn.color#L52
    capability 'Light' // rbn.color#L53
} // rbn.color#L54

private getDEFAULT_MIN_MIREDS() { 153 } // rbn.color#L56
private getDEFAULT_MAX_MIREDS() { 500 } // rbn.color#L57
private getDEFAULT_TRANSITION() { '0A00' } // rbn.color#L58

void standardParseColorControlCluster(final Map descMap) { // rbn.color#L65
    logDebug "standardParseColorControlCluster: ${descMap}" // rbn.color#L66
    if (descMap.attrId == null) { logDebug "standardParseColorControlCluster: no attrId (${descMap})"; return } // rbn.color#L67
    if (descMap.value == null || descMap.value == 'FFFF') { logDebug "standardParseColorControlCluster: invalid value: ${descMap.value}"; return } // rbn.color#L68
    final int value = hexStrToUnsignedInt(descMap.value) // rbn.color#L69
    switch (descMap.attrId) { // rbn.color#L70
        case '0000': // rbn.color#L71
            state.colorHue = Math.round(value * 100 / 254) as Integer // rbn.color#L72
            if (state.zclColorMode != 1) { updateColorHs() } // rbn.color#L73
            break // rbn.color#L74
        case '0001': // rbn.color#L75
            state.colorSaturation = Math.round(value * 100 / 254) as Integer // rbn.color#L76
            if (state.zclColorMode != 1) { updateColorHs() } // rbn.color#L77
            break // rbn.color#L78
        case '0003': // rbn.color#L79
            state.colorXReported = true // rbn.color#L80
            state.colorChanged = state.colorChanged || value / 65536 != state.colorX // rbn.color#L81
            state.colorX = value / 65536 // rbn.color#L82
            updateColorXyIfComplete() // rbn.color#L83
            break // rbn.color#L84
        case '0004': // rbn.color#L85
            state.colorYReported = true // rbn.color#L86
            state.colorChanged = state.colorChanged || value / 65536 != state.colorY // rbn.color#L87
            state.colorY = value / 65536 // rbn.color#L88
            updateColorXyIfComplete() // rbn.color#L89
            break // rbn.color#L90
        case '0007': // rbn.color#L91
            if (value == 0) { logDebug 'standardParseColorControlCluster: colour temperature 0 mireds ignored'; break } // rbn.color#L92
            final int kelvin = Math.round(1000000 / value) as Integer // rbn.color#L93
            state.colorTemperature = kelvin // rbn.color#L94
            sendColorTemperatureEvent([name: 'colorTemperature', value: kelvin, unit: '°K']) // rbn.color#L95
            if (state.zclColorMode == 2) { sendColorNameEvent(setGenericTempName(kelvin)) } // rbn.color#L96
            break // rbn.color#L97
        case '0008': // rbn.color#L98
            state.zclColorMode = value // rbn.color#L99
            sendColorModeEvent([name: 'colorMode', value: value == 2 ? 'CT' : 'RGB']) // rbn.color#L100
            if (value == 2) { if (state.colorTemperature != null) { sendColorNameEvent(setGenericTempName(state.colorTemperature)) } } // rbn.color#L101
            else if (value == 1) { if (state.colorX != null && state.colorY != null) { updateColor(colorXy2Rgb(state.colorX, state.colorY)) } } // rbn.color#L102
            else { updateColorHs() } // rbn.color#L103
            break // rbn.color#L104
        case '400A': // rbn.color#L105
            state.colorCapabilities = value // rbn.color#L106
            logDebug "standardParseColorControlCluster: colour capabilities 0x${descMap.value}" // rbn.color#L107
            break // rbn.color#L108
        case '400B': // rbn.color#L109
            if (state.ct == null) { state.ct = [:] } // rbn.color#L110
            state.ct.minMireds = value // rbn.color#L111
            logDebug "standardParseColorControlCluster: colour temperature minimum ${value} mireds" // rbn.color#L112
            break // rbn.color#L113
        case '400C': // rbn.color#L114
            if (state.ct == null) { state.ct = [:] } // rbn.color#L115
            state.ct.maxMireds = value // rbn.color#L116
            logDebug "standardParseColorControlCluster: colour temperature maximum ${value} mireds" // rbn.color#L117
            break // rbn.color#L118
        default: // rbn.color#L119
            logDebug "standardParseColorControlCluster: attribute 0x${descMap.attrId} value ${descMap.value} not parsed" // rbn.color#L120
            break // rbn.color#L121
    } // rbn.color#L122
} // rbn.color#L123

private void updateColorXyIfComplete() { // rbn.color#L125
    if (!(state.colorChanged || (state.colorXReported && state.colorYReported))) { return } // rbn.color#L126
    state.colorChanged = false // rbn.color#L127
    state.colorXReported = false // rbn.color#L128
    state.colorYReported = false // rbn.color#L129
    if (state.zclColorMode != 1) { return } // rbn.color#L130
    logTrace "Color Change: xy ($state.colorX, $state.colorY)" // rbn.color#L131
    updateColor(colorXy2Rgb(state.colorX, state.colorY)) // rbn.color#L132
} // rbn.color#L133

private void updateColorHs() { // rbn.color#L136
    if (state.colorHue == null || state.colorSaturation == null) { return } // rbn.color#L137
    final Integer hue = state.colorHue as Integer // rbn.color#L138
    final Integer saturation = state.colorSaturation as Integer // rbn.color#L139
    final Map rgb = colorHsv2Rgb(hue / 100, saturation / 100) // rbn.color#L140
    final List<Integer> rgb255 = [rgb.red, rgb.green, rgb.blue].collect { Math.round(it * 255) as Integer } // rbn.color#L141
    final String color = ColorUtils.rgbToHEX(rgb255) // rbn.color#L142
    sendColorEvent([name: 'color', value: color, data: [hue: hue, saturation: saturation, red: rgb255[0], green: rgb255[1], blue: rgb255[2], hex: color], displayed: false]) // rbn.color#L143
    sendHueEvent([name: 'hue', value: hue, displayed: false]) // rbn.color#L144
    sendSaturationEvent([name: 'saturation', value: saturation, displayed: false]) // rbn.color#L145
    if (state.zclColorMode != 2) { sendColorNameEvent(setGenericName(hue, saturation)) } // rbn.color#L146
} // rbn.color#L147

def setColorTemperature(value, level=null, rate=null) { // rbn.color#L154
    logDebug "setColorTemperature($value, $level, $rate)" // rbn.color#L155
    final int minMireds = (state.ct?.minMireds ?: DEFAULT_MIN_MIREDS) as int // rbn.color#L156
    final int maxMireds = (state.ct?.maxMireds ?: DEFAULT_MAX_MIREDS) as int // rbn.color#L157
    final int mireds = Math.max(minMireds, Math.min(maxMireds, Math.round(1000000 / (value as BigDecimal)) as int)) // rbn.color#L158
    List cmds = levelCommands(level, rate) // rbn.color#L159
    cmds += zigbee.command(0x0300, 0x0A, [:], 200, DataType.pack(mireds, DataType.UINT16, true), transitionHex(rate)) // rbn.color#L160
    expectColorMode(2) // rbn.color#L161
    queueColorCommands(cmds) // rbn.color#L162
} // rbn.color#L163

def setColor(value) { // rbn.color#L165
    logDebug "setColor($value)" // rbn.color#L166
    final int hue = Math.round(((value.hue ?: 0) as BigDecimal) * 254 / 100) as int // rbn.color#L167
    final int saturation = Math.round(((value.saturation ?: 0) as BigDecimal) * 254 / 100) as int // rbn.color#L168
    List cmds = levelCommands(value.level, value.rate) // rbn.color#L169
    cmds += zigbee.command(0x0300, 0x06, [:], 200, zigbee.convertToHexString(Math.min(hue, 254), 2), zigbee.convertToHexString(Math.min(saturation, 254), 2), transitionHex(value.rate)) // rbn.color#L170
    expectColorMode(0) // rbn.color#L171
    queueColorCommands(cmds) // rbn.color#L172
} // rbn.color#L173

def setHue(hue) { // rbn.color#L175
    logDebug "setHue: $hue" // rbn.color#L176
    setColor([ hue: hue, saturation: device.currentValue('saturation') ]) // rbn.color#L177
} // rbn.color#L178

def setSaturation(saturation) { // rbn.color#L180
    logDebug "setSaturation: $saturation" // rbn.color#L181
    setColor([ hue: device.currentValue('hue'), saturation: saturation ]) // rbn.color#L182
} // rbn.color#L183

private List levelCommands(level, rate) { // rbn.color#L185
    if (level == null) { return [] } // rbn.color#L186
    state.pendingLevelChange = level // rbn.color#L187
    final int value = Math.min(254, Math.round((level as BigDecimal) * 255 / 100) as int) // rbn.color#L188
    return zigbee.command(0x0008, 0x04, [:], 200, zigbee.convertToHexString(value, 2), rate == null ? 'FFFF' : transitionHex(rate)) // rbn.color#L189
} // rbn.color#L190

private String transitionHex(rate) { // rbn.color#L192
    return rate == null ? DEFAULT_TRANSITION : DataType.pack(Math.round((rate as BigDecimal) * 10) as int, DataType.UINT16, true) // rbn.color#L193
} // rbn.color#L194

private void expectColorMode(final int mode) { // rbn.color#L197
    state.zclColorMode = mode // rbn.color#L198
    sendColorModeEvent([name: 'colorMode', value: mode == 2 ? 'CT' : 'RGB']) // rbn.color#L199
} // rbn.color#L200

private void queueColorCommands(List cmds) { // rbn.color#L203
    if (state.cmds == null) { state.cmds = [] } // rbn.color#L204
    state.cmds += cmds + zigbee.readAttribute(0x0300, 0x0008, [:], 200) // rbn.color#L205
    logTrace "zigbee command: $cmds" // rbn.color#L206
    unschedule(sendZigbeeCommandsDelayed) // rbn.color#L207
    runInMillis(100, sendZigbeeCommandsDelayed) // rbn.color#L208
} // rbn.color#L209

def sendZigbeeCommandsDelayed() { // rbn.color#L211
    List cmds = state.cmds // rbn.color#L212
    if (cmds != null) { // rbn.color#L213
        state.cmds = [] // rbn.color#L214
        sendZigbeeCommands(cmds) // rbn.color#L215
    } // rbn.color#L216
} // rbn.color#L217

List<String> colorRefresh() { // rbn.color#L224
    return zigbee.readAttribute(0x0300, [0x0000, 0x0001, 0x0003, 0x0004, 0x0007, 0x0008], [:], 200) // rbn.color#L225
} // rbn.color#L226

List<String> colorConfig() { // rbn.color#L228
    List<String> cmds = [] // rbn.color#L229
    cmds += zigbee.configureReporting(0x0300, 0x0000, DataType.UINT8, 1, 300, 1, [:], 200) // rbn.color#L230
    cmds += zigbee.configureReporting(0x0300, 0x0001, DataType.UINT8, 1, 300, 1, [:], 200) // rbn.color#L231
    cmds += zigbee.configureReporting(0x0300, 0x0003, DataType.UINT16, 1, 300, 1, [:], 200) // rbn.color#L232
    cmds += zigbee.configureReporting(0x0300, 0x0004, DataType.UINT16, 1, 300, 1, [:], 200) // rbn.color#L233
    cmds += zigbee.configureReporting(0x0300, 0x0007, DataType.UINT16, 1, 300, 1, [:], 200) // rbn.color#L234
    cmds += zigbee.configureReporting(0x0300, 0x0008, DataType.ENUM8, 1, 300, null, [:], 200) // rbn.color#L235
    cmds += zigbee.readAttribute(0x0300, [0x400A, 0x400B, 0x400C], [:], 200) // rbn.color#L236
    return cmds // rbn.color#L237
} // rbn.color#L238

void updatedRGB() { // rbn.color#L240
    logDebug 'updatedBulb()...' // rbn.color#L241
} // rbn.color#L242

List<String> refreshRGB() { // rbn.color#L244
    state.colorChanged = false // rbn.color#L245
    state.colorXReported = false // rbn.color#L246
    state.colorYReported = false // rbn.color#L247
    state.cmds = [] // rbn.color#L248
    List<String> cmds = zigbee.onOffRefresh(200) + zigbee.levelRefresh(201) + colorRefresh() // rbn.color#L249
    logDebug "refreshRGB: ${cmds} " // rbn.color#L250
    return cmds // rbn.color#L251
} // rbn.color#L252

List<String> configureRGB() { // rbn.color#L254
    List<String> cmds = [] // rbn.color#L255
    cmds += zigbee.configureReporting(0x0006, 0x0000, DataType.BOOLEAN, 0, 300, null, [:], 200) // rbn.color#L256
    cmds += zigbee.configureReporting(0x0008, 0x0000, DataType.UINT8, 1, 300, 1, [:], 200) // rbn.color#L257
    cmds += colorConfig() // rbn.color#L258
    logDebug "configureRGB() : ${cmds}" // rbn.color#L259
    return cmds // rbn.color#L260
} // rbn.color#L261

void initVarsRGB(boolean fullInit=false) { // rbn.color#L263
    state.colorChanged = false // rbn.color#L264
    state.colorXReported = false // rbn.color#L265
    state.colorYReported = false // rbn.color#L266
    state.colorX = 0.9999 // rbn.color#L267
    state.colorY = 0.9999 // rbn.color#L268
    state.cmds = [] // rbn.color#L269
    logDebug "initVarsRGB(${fullInit})" // rbn.color#L270
} // rbn.color#L271

void initEventsBulb(boolean fullInit=false) { // rbn.color#L273
    logDebug "initEventsBulb(${fullInit})" // rbn.color#L274
    if ((device.currentState('saturation')?.value == null)) { // rbn.color#L275
        sendEvent(name: 'saturation', value: 0) // rbn.color#L276
    } // rbn.color#L277
    if ((device.currentState('hue')?.value == null)) { // rbn.color#L278
        sendEvent(name: 'hue', value: 0) // rbn.color#L279
    } // rbn.color#L280
    if ((device.currentState('level')?.value == null) || (device.currentState('level')?.value == 0)) { // rbn.color#L281
        sendEvent(name: 'level', value: 100) // rbn.color#L282
    } // rbn.color#L283
} // rbn.color#L284

def updateColor(rgb) { // rbn.color#L294
    logTrace "updateColor: RGB ($rgb.red, $rgb.green, $rgb.blue)" // rbn.color#L295
    def hsv = colorRgb2Hsv(rgb.red, rgb.green, rgb.blue) // rbn.color#L296
    hsv.hue = Math.round(hsv.hue * 100).intValue() // rbn.color#L297
    hsv.saturation = Math.round(hsv.saturation * 100).intValue() // rbn.color#L298
    hsv.level = Math.round(hsv.level * 100).intValue() // rbn.color#L299
    logTrace "updateColor: HSV ($hsv.hue, $hsv.saturation, $hsv.level)" // rbn.color#L300

    rgb.red = Math.round(rgb.red * 255).intValue() // rbn.color#L302
    rgb.green = Math.round(rgb.green * 255).intValue() // rbn.color#L303
    rgb.blue = Math.round(rgb.blue * 255).intValue() // rbn.color#L304
    logTrace "updateColor: RGB ($rgb.red, $rgb.green, $rgb.blue)" // rbn.color#L305

    def color = ColorUtils.rgbToHEX([rgb.red, rgb.green, rgb.blue]) // rbn.color#L307
    logTrace "updateColor: $color" // rbn.color#L308

    sendColorEvent([name: 'color', value: color, data: [ hue: hsv.hue, saturation: hsv.saturation, red: rgb.red, green: rgb.green, blue: rgb.blue, hex: color], displayed: false]) // rbn.color#L310
    sendHueEvent([name: 'hue', value: hsv.hue, displayed: false]) // rbn.color#L311
    sendSaturationEvent([name: 'saturation', value: hsv.saturation, displayed: false]) // rbn.color#L312
    sendColorNameEvent(setGenericName(hsv.hue, hsv.saturation)) // rbn.color#L313
} // rbn.color#L314

void sendColorEvent(map) { // rbn.color#L316
    if (map.value == device.currentValue(map.name)) { // rbn.color#L317
        logDebug "sendColorEvent: ${map.name} is already ${map.value}" // rbn.color#L318
        return // rbn.color#L319
    } // rbn.color#L320
    runInMillis(500, 'sendDelayedColorEvent',  [overwrite: true, data: map]) // rbn.color#L321
} // rbn.color#L322
private void sendDelayedColorEvent(Map map) { // rbn.color#L323
    sendEvent(map) // rbn.color#L324
    logInfo "${map.name} is now ${map.value}" // rbn.color#L325
} // rbn.color#L326

void sendHueEvent(map) { // rbn.color#L328
    if (map.value == device.currentValue(map.name)) { return } // rbn.color#L329
    runInMillis(500, 'sendDelayedHueEvent',  [overwrite: true, data: map]) // rbn.color#L330
} // rbn.color#L331
private void sendDelayedHueEvent(Map map) { // rbn.color#L332
    sendEvent(map) // rbn.color#L333
    logInfo "${map.name} is now ${map.value}" // rbn.color#L334
} // rbn.color#L335

void sendSaturationEvent(map) { // rbn.color#L337
    if (map.value == device.currentValue(map.name)) { return } // rbn.color#L338
    runInMillis(500, 'sendDelayedSaturationEvent',  [overwrite: true, data: map]) // rbn.color#L339
} // rbn.color#L340
private void sendDelayedSaturationEvent(Map map) { // rbn.color#L341
    sendEvent(map) // rbn.color#L342
    logInfo "${map.name} is now ${map.value}" // rbn.color#L343
} // rbn.color#L344

void sendColorModeEvent(map) { // rbn.color#L346
    if (map.value == device.currentValue(map.name)) { return } // rbn.color#L347
    runInMillis(500, 'sendDelayedColorModeEvent',  [overwrite: true, data: map]) // rbn.color#L348
} // rbn.color#L349
private void sendDelayedColorModeEvent(Map map) { // rbn.color#L350
    sendEvent(map) // rbn.color#L351
    logInfo "${map.name} is now ${map.value}" // rbn.color#L352
} // rbn.color#L353

void sendColorNameEvent(map) { // rbn.color#L355
    if (map.value == device.currentValue(map.name)) { return } // rbn.color#L356
    runInMillis(500, 'sendDelayedColorNameEvent',  [overwrite: true, data: map]) // rbn.color#L357
} // rbn.color#L358
private void sendDelayedColorNameEvent(Map map) { // rbn.color#L359
    sendEvent(map) // rbn.color#L360
    logInfo "${map.name} is now ${map.value}" // rbn.color#L361
} // rbn.color#L362

void sendColorTemperatureEvent(map) { // rbn.color#L364
    if (map.value == device.currentValue(map.name)) { return } // rbn.color#L365
    runInMillis(500, 'sendDelayedColorTemperatureEvent',  [overwrite: true, data: map]) // rbn.color#L366
} // rbn.color#L367
private void sendDelayedColorTemperatureEvent(Map map) { // rbn.color#L368
    sendEvent(map) // rbn.color#L369
    logInfo "${map.name} is now ${map.value}" // rbn.color#L370
} // rbn.color#L371

def setGenericTempName(temp) { // rbn.color#L373
    if (!temp) return // rbn.color#L374
    String genericName // rbn.color#L375
    int value = temp.toInteger() // rbn.color#L376
    if (value <= 2000) genericName = 'Sodium' // rbn.color#L377
    else if (value <= 2100) genericName = 'Starlight' // rbn.color#L378
    else if (value < 2400) genericName = 'Sunrise' // rbn.color#L379
    else if (value < 2800) genericName = 'Incandescent' // rbn.color#L380
    else if (value < 3300) genericName = 'Soft White' // rbn.color#L381
    else if (value < 3500) genericName = 'Warm White' // rbn.color#L382
    else if (value < 4150) genericName = 'Moonlight' // rbn.color#L383
    else if (value <= 5000) genericName = 'Horizon' // rbn.color#L384
    else if (value < 5500) genericName = 'Daylight' // rbn.color#L385
    else if (value < 6000) genericName = 'Electronic' // rbn.color#L386
    else if (value <= 6500) genericName = 'Skylight' // rbn.color#L387
    else if (value < 20000) genericName = 'Polar' // rbn.color#L388
    String descriptionText = "${device.getDisplayName()} color is ${genericName}" // rbn.color#L389
    return createEvent(name: 'colorName', value: genericName ,descriptionText: descriptionText) // rbn.color#L390
} // rbn.color#L391

def setGenericName(hue, saturation = null) { // rbn.color#L393
    String colorName // rbn.color#L394
    if (saturation != null && saturation.toInteger() == 0) { // rbn.color#L395
        return createEvent(name: 'colorName', value: 'White', descriptionText: "${device.getDisplayName()} color is White") // rbn.color#L396
    } // rbn.color#L397
    hue = hue.toInteger() // rbn.color#L398
    hue = (hue * 3.6) // rbn.color#L399
    switch (hue.toInteger()) { // rbn.color#L400
        case 0..15: colorName = 'Red' // rbn.color#L401
            break // rbn.color#L402
        case 16..45: colorName = 'Orange' // rbn.color#L403
            break // rbn.color#L404
        case 46..75: colorName = 'Yellow' // rbn.color#L405
            break // rbn.color#L406
        case 76..105: colorName = 'Chartreuse' // rbn.color#L407
            break // rbn.color#L408
        case 106..135: colorName = 'Green' // rbn.color#L409
            break // rbn.color#L410
        case 136..165: colorName = 'Spring' // rbn.color#L411
            break // rbn.color#L412
        case 166..195: colorName = 'Cyan' // rbn.color#L413
            break // rbn.color#L414
        case 196..225: colorName = 'Azure' // rbn.color#L415
            break // rbn.color#L416
        case 226..255: colorName = 'Blue' // rbn.color#L417
            break // rbn.color#L418
        case 256..285: colorName = 'Violet' // rbn.color#L419
            break // rbn.color#L420
        case 286..315: colorName = 'Magenta' // rbn.color#L421
            break // rbn.color#L422
        case 316..345: colorName = 'Rose' // rbn.color#L423
            break // rbn.color#L424
        case 346..360: colorName = 'Red' // rbn.color#L425
            break // rbn.color#L426
    } // rbn.color#L427
    String descriptionText = "${device.getDisplayName()} color is ${colorName}" // rbn.color#L428
    return createEvent(name: 'colorName', value: colorName ,descriptionText: descriptionText) // rbn.color#L429
} // rbn.color#L430

def colorGammaRevert(component) { // rbn.color#L434
    return (component <= 0.0031308) ? 12.92 * component : (1.0 + 0.055) * Math.pow(component, (1.0 / 2.4)) - 0.055 // rbn.color#L435
} // rbn.color#L436

def colorXy2Rgb(x = 255, y = 255) { // rbn.color#L438
    logTrace "< Color xy: ($x, $y)" // rbn.color#L439
    if (y == 0) return [red: 0, green: 0, blue: 0] // rbn.color#L440
    def Y = 1 // rbn.color#L441
    def X = (Y / y) * x // rbn.color#L442
    def Z = (Y / y) * (1.0 - x - y) // rbn.color#L443

    logTrace "< Color XYZ: ($X, $Y, $Z)" // rbn.color#L445

    def M = [ // rbn.color#L448
            [  3.2410032, -1.5373990, -0.4986159 ], // rbn.color#L449
            [ -0.9692243,  1.8759300,  0.0415542 ], // rbn.color#L450
            [  0.0556394, -0.2040112,  1.0571490 ] // rbn.color#L451
    ] // rbn.color#L452

    def r = X * M[0][0] + Y * M[0][1] + Z * M[0][2] // rbn.color#L454
    def g = X * M[1][0] + Y * M[1][1] + Z * M[1][2] // rbn.color#L455
    def b = X * M[2][0] + Y * M[2][1] + Z * M[2][2] // rbn.color#L456

    def max = [r, g, b].max() // rbn.color#L458
    r = colorGammaRevert(r / max) // rbn.color#L459
    g = colorGammaRevert(g / max) // rbn.color#L460
    b = colorGammaRevert(b / max) // rbn.color#L461

    logTrace "< Color RGB: ($r, $g, $b)" // rbn.color#L463

    [red: r, green: g, blue: b] // rbn.color#L465
} // rbn.color#L466

def colorHsv2Rgb(h, s) { // rbn.color#L468
    logTrace "< Color HSV: ($h, $s, 1)" // rbn.color#L469

    def r // rbn.color#L471
    def g // rbn.color#L472
    def b // rbn.color#L473

    if (s == 0) { // rbn.color#L475
        r = 1 // rbn.color#L476
        g = 1 // rbn.color#L477
        b = 1 // rbn.color#L478
    } // rbn.color#L479
    else { // rbn.color#L480
        def region = (6 * h).intValue() // rbn.color#L481
        def remainder = 6 * h - region // rbn.color#L482

        def p = 1 - s // rbn.color#L484
        def q = 1 - s * remainder // rbn.color#L485
        def t = 1 - s * (1 - remainder) // rbn.color#L486

        if (region == 0) { // rbn.color#L488
            r = 1 // rbn.color#L489
            g = t // rbn.color#L490
            b = p // rbn.color#L491
        } // rbn.color#L492
        else if (region == 1) { // rbn.color#L493
            r = q // rbn.color#L494
            g = 1 // rbn.color#L495
            b = p // rbn.color#L496
        } // rbn.color#L497
        else if (region == 2) { // rbn.color#L498
            r = p // rbn.color#L499
            g = 1 // rbn.color#L500
            b = t // rbn.color#L501
        } // rbn.color#L502
        else if (region == 3) { // rbn.color#L503
            r = p // rbn.color#L504
            g = q // rbn.color#L505
            b = 1 // rbn.color#L506
        } // rbn.color#L507
        else if (region == 4) { // rbn.color#L508
            r = t // rbn.color#L509
            g = p // rbn.color#L510
            b = 1 // rbn.color#L511
        } // rbn.color#L512
        else { // rbn.color#L513
            r = 1 // rbn.color#L514
            g = p // rbn.color#L515
            b = q // rbn.color#L516
        } // rbn.color#L517
    } // rbn.color#L518

    logTrace "< Color RGB: ($r, $g, $b)" // rbn.color#L520

    [red: r, green: g, blue: b] // rbn.color#L522
} // rbn.color#L523

def colorRgb2Hsv(r, g, b) { // rbn.color#L525
    logTrace "> Color RGB: ($r, $g, $b)" // rbn.color#L526

    def min = [r, g, b].min() // rbn.color#L528
    def max = [r, g, b].max() // rbn.color#L529
    def delta = max - min // rbn.color#L530

    def h // rbn.color#L532
    def s // rbn.color#L533
    def v = max // rbn.color#L534

    if (delta == 0) { // rbn.color#L536
        h = 0 // rbn.color#L537
        s = 0 // rbn.color#L538
    } // rbn.color#L539
    else { // rbn.color#L540
        s = delta / max // rbn.color#L541
        if (r == max) h = ( g - b ) / delta // rbn.color#L542
        else if (g == max) h = 2 + ( b - r ) / delta // rbn.color#L543
        else h = 4 + ( r - g ) / delta // rbn.color#L544
        h /= 6 // rbn.color#L545

        if (h < 0) h += 1 // rbn.color#L547
    } // rbn.color#L548

    logTrace "> Color HSV: ($h, $s, $v)" // rbn.color#L550

    return [ hue: h, saturation: s, level: v ] // rbn.color#L552
} // rbn.color#L553
// ~~~~~ end include rbn.color ~~~~~

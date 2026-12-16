/* groovylint-disable CompileStatic, CouldBeSwitchStatement, DuplicateListLiteral, DuplicateNumberLiteral, DuplicateStringLiteral, ImplicitClosureParameter, ImplicitReturnStatement, Instanceof, LineLength, MethodCount, MethodSize, NoDouble, NoFloat, NoWildcardImports, ParameterCount, ParameterName, PublicMethodsBeforeNonPublicMethods, StaticMethodsBeforeInstanceMethods, UnnecessaryElseStatement, UnnecessaryGetter, UnnecessaryPublicModifier, UnnecessarySetter, UnusedImport */
library(
    base: 'driver', author: 'Krassimir Kossev', category: 'zigbee', description: 'Color Control Library', name: 'color', namespace: 'rbn',
    importUrl: '', documentationLink: '',
    version: '3.2.0'
)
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
 *
 * ver. 3.2.0  2024-05-31 kkossev  - commonLib 3.2.0 allignment
 *
 *                                   TODO:
*/

static String colorLibVersion()   { '3.2.0' }
static String colorLibStamp() { '2026/12/15 2:30 PM' }

import hubitat.helper.ColorUtils

metadata {
    capability 'Actuator'
    capability 'Color Control'
    capability 'Color Temperature'  // Attributes: colorName - STRING, colorTemperature - NUMBER, unit:°K; Commands:setColorTemperature(colortemperature, level, transitionTime)
    capability 'ColorMode'          // Attributes:  colorMode - ENUM ["CT", "RGB", "EFFECTS"]
    capability 'Switch'
    capability 'Light'
}

private getDEFAULT_MIN_MIREDS() { 153 }
private getDEFAULT_MAX_MIREDS() { 500 }
private getDEFAULT_TRANSITION() { '0A00' }     // 1 s in tenths, little-endian

/*
 * -----------------------------------------------------------------------------
 * ColorControl Cluster            0x0300
 * -----------------------------------------------------------------------------
*/
void standardParseColorControlCluster(final Map descMap) {
    logDebug "standardParseColorControlCluster: ${descMap}"
    if (descMap.attrId == null) { logDebug "standardParseColorControlCluster: no attrId (${descMap})"; return }
    if (descMap.value == null || descMap.value == 'FFFF') { logDebug "standardParseColorControlCluster: invalid value: ${descMap.value}"; return } // invalid or unknown value
    final int value = hexStrToUnsignedInt(descMap.value)
    switch (descMap.attrId) {
        case '0000':    // currentHue, 0..254
            state.colorHue = Math.round(value * 100 / 254) as Integer
            if (state.zclColorMode != 1) { updateColorHs() }
            break
        case '0001':    // currentSaturation, 0..254
            state.colorSaturation = Math.round(value * 100 / 254) as Integer
            if (state.zclColorMode != 1) { updateColorHs() }
            break
        case '0003':    // currentX
            state.colorXReported = true
            state.colorChanged = state.colorChanged || value / 65536 != state.colorX
            state.colorX = value / 65536
            updateColorXyIfComplete()
            break
        case '0004':    // currentY
            state.colorYReported = true
            state.colorChanged = state.colorChanged || value / 65536 != state.colorY
            state.colorY = value / 65536
            updateColorXyIfComplete()
            break
        case '0007':    // colorTemperatureMireds
            if (value == 0) { logDebug 'standardParseColorControlCluster: colour temperature 0 mireds ignored'; break }
            final int kelvin = Math.round(1000000 / value) as Integer
            state.colorTemperature = kelvin
            sendColorTemperatureEvent([name: 'colorTemperature', value: kelvin, unit: '°K'])
            if (state.zclColorMode == 2) { sendColorNameEvent(setGenericTempName(kelvin)) }
            break
        case '0008':    // colorMode: 0 hue/saturation, 1 XY, 2 colour temperature
            state.zclColorMode = value
            sendColorModeEvent([name: 'colorMode', value: value == 2 ? 'CT' : 'RGB'])
            if (value == 2) { if (state.colorTemperature != null) { sendColorNameEvent(setGenericTempName(state.colorTemperature)) } }
            else if (value == 1) { if (state.colorX != null && state.colorY != null) { updateColor(colorXy2Rgb(state.colorX, state.colorY)) } }
            else { updateColorHs() }
            break
        case '400A':    // colorCapabilities
            state.colorCapabilities = value
            logDebug "standardParseColorControlCluster: colour capabilities 0x${descMap.value}"
            break
        case '400B':    // colorTempPhysicalMinMireds
            if (state.ct == null) { state.ct = [:] }
            state.ct.minMireds = value
            logDebug "standardParseColorControlCluster: colour temperature minimum ${value} mireds"
            break
        case '400C':    // colorTempPhysicalMaxMireds
            if (state.ct == null) { state.ct = [:] }
            state.ct.maxMireds = value
            logDebug "standardParseColorControlCluster: colour temperature maximum ${value} mireds"
            break
        default:
            logDebug "standardParseColorControlCluster: attribute 0x${descMap.attrId} value ${descMap.value} not parsed"
            break
    }
}

private void updateColorXyIfComplete() {
    if (!(state.colorChanged || (state.colorXReported && state.colorYReported))) { return }
    state.colorChanged = false
    state.colorXReported = false
    state.colorYReported = false
    if (state.zclColorMode != 1) { return }
    logTrace "Color Change: xy ($state.colorX, $state.colorY)"
    updateColor(colorXy2Rgb(state.colorX, state.colorY))        // sends a bunch of events!
}

// Hue and saturation as the device reported them, on the 0..100 scale.
private void updateColorHs() {
    if (state.colorHue == null || state.colorSaturation == null) { return }
    final Integer hue = state.colorHue as Integer
    final Integer saturation = state.colorSaturation as Integer
    final Map rgb = colorHsv2Rgb(hue / 100, saturation / 100)
    final List<Integer> rgb255 = [rgb.red, rgb.green, rgb.blue].collect { Math.round(it * 255) as Integer }
    final String color = ColorUtils.rgbToHEX(rgb255)
    sendColorEvent([name: 'color', value: color, data: [hue: hue, saturation: saturation, red: rgb255[0], green: rgb255[1], blue: rgb255[2], hex: color], displayed: false])
    sendHueEvent([name: 'hue', value: hue, displayed: false])
    sendSaturationEvent([name: 'saturation', value: saturation, displayed: false])
    if (state.zclColorMode != 2) { sendColorNameEvent(setGenericName(hue, saturation)) }
}

/*
 * -----------------------------------------------------------------------------
 * Commands
 * -----------------------------------------------------------------------------
*/
def setColorTemperature(value, level=null, rate=null) {
    logDebug "setColorTemperature($value, $level, $rate)"
    final int minMireds = (state.ct?.minMireds ?: DEFAULT_MIN_MIREDS) as int
    final int maxMireds = (state.ct?.maxMireds ?: DEFAULT_MAX_MIREDS) as int
    final int mireds = Math.max(minMireds, Math.min(maxMireds, Math.round(1000000 / (value as BigDecimal)) as int))
    List cmds = levelCommands(level, rate)
    cmds += zigbee.command(0x0300, 0x0A, [:], 200, DataType.pack(mireds, DataType.UINT16, true), transitionHex(rate))
    expectColorMode(2)
    queueColorCommands(cmds)
}

def setColor(value) {
    logDebug "setColor($value)"
    final int hue = Math.round(((value.hue ?: 0) as BigDecimal) * 254 / 100) as int
    final int saturation = Math.round(((value.saturation ?: 0) as BigDecimal) * 254 / 100) as int
    List cmds = levelCommands(value.level, value.rate)
    cmds += zigbee.command(0x0300, 0x06, [:], 200, zigbee.convertToHexString(Math.min(hue, 254), 2), zigbee.convertToHexString(Math.min(saturation, 254), 2), transitionHex(value.rate))
    expectColorMode(0)
    queueColorCommands(cmds)
}

def setHue(hue) {
    logDebug "setHue: $hue"
    setColor([ hue: hue, saturation: device.currentValue('saturation') ])
}

def setSaturation(saturation) {
    logDebug "setSaturation: $saturation"
    setColor([ hue: device.currentValue('hue'), saturation: saturation ])
}

private List levelCommands(level, rate) {
    if (level == null) { return [] }
    state.pendingLevelChange = level
    final int value = Math.min(254, Math.round((level as BigDecimal) * 255 / 100) as int)
    return zigbee.command(0x0008, 0x04, [:], 200, zigbee.convertToHexString(value, 2), rate == null ? 'FFFF' : transitionHex(rate))
}

private String transitionHex(rate) {
    return rate == null ? DEFAULT_TRANSITION : DataType.pack(Math.round((rate as BigDecimal) * 10) as int, DataType.UINT16, true)
}

// The mode the command puts the device in, shown at once; the 0x0008 read queued after the command confirms or corrects it.
private void expectColorMode(final int mode) {
    state.zclColorMode = mode
    sendColorModeEvent([name: 'colorMode', value: mode == 2 ? 'CT' : 'RGB'])
}

// Shares state.cmds with rbn.level's setLevelBulb(), so a colour and a level sent together leave as one dispatch.
private void queueColorCommands(List cmds) {
    if (state.cmds == null) { state.cmds = [] }
    state.cmds += cmds + zigbee.readAttribute(0x0300, 0x0008, [:], 200)
    logTrace "zigbee command: $cmds"
    unschedule(sendZigbeeCommandsDelayed)
    runInMillis(100, sendZigbeeCommandsDelayed)
}

def sendZigbeeCommandsDelayed() {
    List cmds = state.cmds
    if (cmds != null) {
        state.cmds = []
        sendZigbeeCommands(cmds)
    }
}

/*
 * -----------------------------------------------------------------------------
 * Refresh, configure, initialization hooks
 * -----------------------------------------------------------------------------
*/
List<String> colorRefresh() {
    return zigbee.readAttribute(0x0300, [0x0000, 0x0001, 0x0003, 0x0004, 0x0007, 0x0008], [:], 200)
}

List<String> colorConfig() {
    List<String> cmds = []
    cmds += zigbee.configureReporting(0x0300, 0x0000, DataType.UINT8, 1, 300, 1, [:], 200)      // currentHue
    cmds += zigbee.configureReporting(0x0300, 0x0001, DataType.UINT8, 1, 300, 1, [:], 200)      // currentSaturation
    cmds += zigbee.configureReporting(0x0300, 0x0003, DataType.UINT16, 1, 300, 1, [:], 200)     // currentX
    cmds += zigbee.configureReporting(0x0300, 0x0004, DataType.UINT16, 1, 300, 1, [:], 200)     // currentY
    cmds += zigbee.configureReporting(0x0300, 0x0007, DataType.UINT16, 1, 300, 1, [:], 200)     // colorTemperatureMireds
    cmds += zigbee.configureReporting(0x0300, 0x0008, DataType.ENUM8, 1, 300, null, [:], 200)   // colorMode
    cmds += zigbee.readAttribute(0x0300, [0x400A, 0x400B, 0x400C], [:], 200)                    // capabilities, CT range
    return cmds
}

void updatedRGB() {
    logDebug 'updatedBulb()...'
}

List<String> refreshRGB() {
    state.colorChanged = false
    state.colorXReported = false
    state.colorYReported = false
    state.cmds = []
    List<String> cmds = zigbee.onOffRefresh(200) + zigbee.levelRefresh(201) + colorRefresh()
    logDebug "refreshRGB: ${cmds} "
    return cmds
}

List<String> configureRGB() {
    List<String> cmds = []
    cmds += zigbee.configureReporting(0x0006, 0x0000, DataType.BOOLEAN, 0, 300, null, [:], 200)    // on/off
    cmds += zigbee.configureReporting(0x0008, 0x0000, DataType.UINT8, 1, 300, 1, [:], 200)        // level
    cmds += colorConfig()
    logDebug "configureRGB() : ${cmds}"
    return cmds
}

void initVarsRGB(boolean fullInit=false) {
    state.colorChanged = false
    state.colorXReported = false
    state.colorYReported = false
    state.colorX = 0.9999
    state.colorY = 0.9999
    state.cmds = []
    logDebug "initVarsRGB(${fullInit})"
}

void initEventsBulb(boolean fullInit=false) {
    logDebug "initEventsBulb(${fullInit})"
    if ((device.currentState('saturation')?.value == null)) {
        sendEvent(name: 'saturation', value: 0)
    }
    if ((device.currentState('hue')?.value == null)) {
        sendEvent(name: 'hue', value: 0)
    }
    if ((device.currentState('level')?.value == null) || (device.currentState('level')?.value == 0)) {
        sendEvent(name: 'level', value: 100)
    }
}

/*
 * -----------------------------------------------------------------------------
 * Events (delayed 500 ms so a burst of reports for one change yields one event each)
 * -----------------------------------------------------------------------------
*/
// all the code below is borrowed from Ivar Holand's "IKEA Tradfri RGBW Light HE v2" driver
// -----------------------------------------------------------------------------------------

def updateColor(rgb) {
    logTrace "updateColor: RGB ($rgb.red, $rgb.green, $rgb.blue)"
    def hsv = colorRgb2Hsv(rgb.red, rgb.green, rgb.blue)
    hsv.hue = Math.round(hsv.hue * 100).intValue()
    hsv.saturation = Math.round(hsv.saturation * 100).intValue()
    hsv.level = Math.round(hsv.level * 100).intValue()
    logTrace "updateColor: HSV ($hsv.hue, $hsv.saturation, $hsv.level)"

    rgb.red = Math.round(rgb.red * 255).intValue()
    rgb.green = Math.round(rgb.green * 255).intValue()
    rgb.blue = Math.round(rgb.blue * 255).intValue()
    logTrace "updateColor: RGB ($rgb.red, $rgb.green, $rgb.blue)"

    def color = ColorUtils.rgbToHEX([rgb.red, rgb.green, rgb.blue])
    logTrace "updateColor: $color"

    sendColorEvent([name: 'color', value: color, data: [ hue: hsv.hue, saturation: hsv.saturation, red: rgb.red, green: rgb.green, blue: rgb.blue, hex: color], displayed: false])
    sendHueEvent([name: 'hue', value: hsv.hue, displayed: false])
    sendSaturationEvent([name: 'saturation', value: hsv.saturation, displayed: false])
    sendColorNameEvent(setGenericName(hsv.hue, hsv.saturation))
}

void sendColorEvent(map) {
    if (map.value == device.currentValue(map.name)) {
        logDebug "sendColorEvent: ${map.name} is already ${map.value}"
        return
    }
    runInMillis(500, 'sendDelayedColorEvent',  [overwrite: true, data: map])
}
private void sendDelayedColorEvent(Map map) {
    sendEvent(map)
    logInfo "${map.name} is now ${map.value}"
}

void sendHueEvent(map) {
    if (map.value == device.currentValue(map.name)) { return }
    runInMillis(500, 'sendDelayedHueEvent',  [overwrite: true, data: map])
}
private void sendDelayedHueEvent(Map map) {
    sendEvent(map)
    logInfo "${map.name} is now ${map.value}"
}

void sendSaturationEvent(map) {
    if (map.value == device.currentValue(map.name)) { return }
    runInMillis(500, 'sendDelayedSaturationEvent',  [overwrite: true, data: map])
}
private void sendDelayedSaturationEvent(Map map) {
    sendEvent(map)
    logInfo "${map.name} is now ${map.value}"
}

void sendColorModeEvent(map) {
    if (map.value == device.currentValue(map.name)) { return }
    runInMillis(500, 'sendDelayedColorModeEvent',  [overwrite: true, data: map])
}
private void sendDelayedColorModeEvent(Map map) {
    sendEvent(map)
    logInfo "${map.name} is now ${map.value}"
}

void sendColorNameEvent(map) {
    if (map.value == device.currentValue(map.name)) { return }
    runInMillis(500, 'sendDelayedColorNameEvent',  [overwrite: true, data: map])
}
private void sendDelayedColorNameEvent(Map map) {
    sendEvent(map)
    logInfo "${map.name} is now ${map.value}"
}

void sendColorTemperatureEvent(map) {
    if (map.value == device.currentValue(map.name)) { return }
    runInMillis(500, 'sendDelayedColorTemperatureEvent',  [overwrite: true, data: map])
}
private void sendDelayedColorTemperatureEvent(Map map) {
    sendEvent(map)
    logInfo "${map.name} is now ${map.value}"
}

def setGenericTempName(temp) {
    if (!temp) return
    String genericName
    int value = temp.toInteger()
    if (value <= 2000) genericName = 'Sodium'
    else if (value <= 2100) genericName = 'Starlight'
    else if (value < 2400) genericName = 'Sunrise'
    else if (value < 2800) genericName = 'Incandescent'
    else if (value < 3300) genericName = 'Soft White'
    else if (value < 3500) genericName = 'Warm White'
    else if (value < 4150) genericName = 'Moonlight'
    else if (value <= 5000) genericName = 'Horizon'
    else if (value < 5500) genericName = 'Daylight'
    else if (value < 6000) genericName = 'Electronic'
    else if (value <= 6500) genericName = 'Skylight'
    else if (value < 20000) genericName = 'Polar'
    String descriptionText = "${device.getDisplayName()} color is ${genericName}"
    return createEvent(name: 'colorName', value: genericName ,descriptionText: descriptionText)
}

def setGenericName(hue, saturation = null) {
    String colorName
    if (saturation != null && saturation.toInteger() == 0) {
        return createEvent(name: 'colorName', value: 'White', descriptionText: "${device.getDisplayName()} color is White")
    }
    hue = hue.toInteger()
    hue = (hue * 3.6)
    switch (hue.toInteger()) {
        case 0..15: colorName = 'Red'
            break
        case 16..45: colorName = 'Orange'
            break
        case 46..75: colorName = 'Yellow'
            break
        case 76..105: colorName = 'Chartreuse'
            break
        case 106..135: colorName = 'Green'
            break
        case 136..165: colorName = 'Spring'
            break
        case 166..195: colorName = 'Cyan'
            break
        case 196..225: colorName = 'Azure'
            break
        case 226..255: colorName = 'Blue'
            break
        case 256..285: colorName = 'Violet'
            break
        case 286..315: colorName = 'Magenta'
            break
        case 316..345: colorName = 'Rose'
            break
        case 346..360: colorName = 'Red'
            break
    }
    String descriptionText = "${device.getDisplayName()} color is ${colorName}"
    return createEvent(name: 'colorName', value: colorName ,descriptionText: descriptionText)
}

// Color Management functions

def colorGammaRevert(component) {
    return (component <= 0.0031308) ? 12.92 * component : (1.0 + 0.055) * Math.pow(component, (1.0 / 2.4)) - 0.055
}

def colorXy2Rgb(x = 255, y = 255) {
    logTrace "< Color xy: ($x, $y)"
    if (y == 0) return [red: 0, green: 0, blue: 0]  // patch! Added KK 05/31/2024
    def Y = 1
    def X = (Y / y) * x
    def Z = (Y / y) * (1.0 - x - y)

    logTrace "< Color XYZ: ($X, $Y, $Z)"

    // sRGB, Reference White D65
    def M = [
            [  3.2410032, -1.5373990, -0.4986159 ],
            [ -0.9692243,  1.8759300,  0.0415542 ],
            [  0.0556394, -0.2040112,  1.0571490 ]
    ]

    def r = X * M[0][0] + Y * M[0][1] + Z * M[0][2]
    def g = X * M[1][0] + Y * M[1][1] + Z * M[1][2]
    def b = X * M[2][0] + Y * M[2][1] + Z * M[2][2]

    def max = [r, g, b].max()
    r = colorGammaRevert(r / max)
    g = colorGammaRevert(g / max)
    b = colorGammaRevert(b / max)

    logTrace "< Color RGB: ($r, $g, $b)"

    [red: r, green: g, blue: b]
}

def colorHsv2Rgb(h, s) {
    logTrace "< Color HSV: ($h, $s, 1)"

    def r
    def g
    def b

    if (s == 0) {
        r = 1
        g = 1
        b = 1
    }
    else {
        def region = (6 * h).intValue()
        def remainder = 6 * h - region

        def p = 1 - s
        def q = 1 - s * remainder
        def t = 1 - s * (1 - remainder)

        if (region == 0) {
            r = 1
            g = t
            b = p
        }
        else if (region == 1) {
            r = q
            g = 1
            b = p
        }
        else if (region == 2) {
            r = p
            g = 1
            b = t
        }
        else if (region == 3) {
            r = p
            g = q
            b = 1
        }
        else if (region == 4) {
            r = t
            g = p
            b = 1
        }
        else {
            r = 1
            g = p
            b = q
        }
    }

    logTrace "< Color RGB: ($r, $g, $b)"

    [red: r, green: g, blue: b]
}

def colorRgb2Hsv(r, g, b) {
    logTrace "> Color RGB: ($r, $g, $b)"

    def min = [r, g, b].min()
    def max = [r, g, b].max()
    def delta = max - min

    def h
    def s
    def v = max

    if (delta == 0) {
        h = 0
        s = 0
    }
    else {
        s = delta / max
        if (r == max) h = ( g - b ) / delta            // between yellow & magenta
        else if (g == max) h = 2 + ( b - r ) / delta    // between cyan & yellow
        else h = 4 + ( r - g ) / delta                // between magenta & cyan
        h /= 6

        if (h < 0) h += 1
    }

    logTrace "> Color HSV: ($h, $s, $v)"

    return [ hue: h, saturation: s, level: v ]
}

// ----------- end of Ivar Holand's "IKEA Tradfri RGBW Light HE v2" driver code ------------

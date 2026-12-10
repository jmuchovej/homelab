# Letters in multi-tap order: a letter's position on its key is its press count.
const KEYPAD = {
  "2": "abc"
  "3": "def"
  "4": "ghi"
  "5": "jkl"
  "6": "mno"
  "7": "pqrs"
  "8": "tuv"
  "9": "wxyz"
}

def map-char [c: string]: nothing -> record {
  let l = ($c | str lowercase)
  if $l =~ '^[0-9]$' {
    return {char: $c, key: ($l | into int), presses: $l}
  }
  let hit = ($KEYPAD | transpose key letters | where {|k| $k.letters | str contains $l })
  if ($hit | is-empty) {
    return {char: $c, key: null, presses: null}
  }
  let key = ($hit | first | get key)
  let taps = ($hit | first | get letters | str index-of $l) + 1
  {char: $c, key: ($key | into int), presses: (1..$taps | each { $key } | str join)}
}

def candidate [strategy: string, digits: string, derivation: string]: nothing -> record {
  let port = if ($digits | str length) <= 5 { $digits | into int } else { null }
  let range = if $port == null or $port > 65535 {
    "invalid"
  } else if $port >= 49152 {
    "dynamic"
  } else if $port >= 1024 {
    "user"
  } else {
    "system"
  }
  {
    strategy: $strategy
    port: (if $range == "invalid" { null } else { $port })
    range: $range
    derivation: $derivation
  }
}

# Derive candidate port numbers from a name's T9 keypad spelling.
#
# Each strategy reports its IANA range: system < 1024 <= user < 49152 <= dynamic <= 65535,
# anything above is invalid (port is null).
#
#   dedup         digits with consecutive repeats collapsed     llm-tom   -> 556-866 -> 5686
#   prefix        first 5 deduped digits, or 4 if 5 > 65535     waypoints -> 929764687 -> 9297
#   word-sums     each word's digit sum, concatenated           llm-tom marimo -> 36 ++ 31 -> 3631
#   keypress-sum  multi-tap press groups summed as numbers      waypoints -> 9 + 2 + 999 + ... -> 9978
#
# Letters are case-insensitive and digits stand for themselves.
# Any other character is kept in the spelling but contributes no digits.
def main [
  ...name: string # the name; separate args and whitespace both split it into words
  --json # print one JSON object instead of tables
] {
  let words = ($name | str join " " | split row -r '\s+' | where $it != "")
  if ($words | is-empty) {
    error make {msg: "mkport: no name given"}
  }

  let spelled = ($words | each {|w| $w | split chars | each {|c| map-char $c } })
  let chars = ($spelled | flatten)
  let keys = ($chars | get key | compact)
  if ($keys | is-empty) {
    error make {msg: "mkport: nothing in the name maps to a keypad digit"}
  }

  let t9 = ($spelled
    | each {|cs| $cs | each {|c| if $c.key == null { $c.char } else { $c.key | into string } } | str join }
    | str join " ")
  let keypresses = ($spelled
    | each {|cs| $cs | each {|c| $c.presses | default $c.char } | str join "#" | str replace -a -r '#?([^0-9#]+)#?' '$1' }
    | str join " ")

  let deduped = ($keys
    | reduce -f [] {|d, acc| if ($acc | last 1) == [$d] { $acc } else { $acc | append $d } }
    | each { into string }
    | str join)

  let five = ($deduped | str substring 0..4)
  let prefix = if ($five | str length) == 5 and ($five | into int) <= 65535 { $five } else { $deduped | str substring 0..3 }
  let prefix_why = if ($five | str length) == 5 and $prefix != $five { $" \(($five) > 65535\)" } else { "" }

  let word_keys = ($spelled | each {|cs| $cs | get key | compact } | where ($it | is-not-empty))
  let sums = ($word_keys | each { math sum | into string })
  let terms = ($word_keys | each {|ks| "(" ++ ($ks | each { into string } | str join "+") ++ ")" } | str join " ++ ")

  let groups = ($chars | get presses | compact)
  let total = ($groups | each { into int } | math sum | into string)

  let ports = [
    (candidate "dedup" $deduped $"($t9) -> ($deduped)")
    (candidate "prefix" $prefix $"($deduped) -> ($prefix)($prefix_why)")
    (candidate "word-sums" ($sums | str join) $"($terms) = ($sums | str join ' ++ ')")
    (candidate "keypress-sum" $total $"($groups | str join ' + ') = ($total)")
  ]

  let result = {
    input: ($words | str join " ")
    t9: $t9
    keypresses: $keypresses
    chars: $chars
    ports: $ports
  }

  if $json {
    $result | to json
  } else {
    print ($result | reject chars ports)
    print ($chars | table --index false)
    print ($ports | table --index false)
  }
}

#!/usr/bin/env nu

# `conditional-mcp <condition> <command> ...args`: exec the MCP server when
# `condition` holds in the cwd; otherwise answer as an MCP server with no
# capabilities. `condition` is JSON, `{ markers: [file, ...], probe: <nu> }`:
# it holds when any marker exists in the cwd or an ancestor, or when `probe`
# evaluates to `true`.

def find-up [start: string, file: string] {
  mut dir = $start
  loop {
    if ($dir | path join $file | path exists) { return $dir }
    let parent = $dir | path dirname
    if $parent == $dir { return "" }
    $dir = $parent
  }
}

def holds [condition: record]: nothing -> bool {
  let markers = $condition.markers? | default []
  if ($markers | any {|m| find-up $env.PWD $m | is-not-empty }) { return true }

  let probe = $condition.probe?
  if $probe == null { return false }
  let result = do { ^$nu.current-exe --no-config-file --commands $probe } | complete
  $result.exit_code == 0 and ($result.stdout | str trim) == "true"
}

def reply [id: any, body: record] {
  print ({ jsonrpc: "2.0", id: $id } | merge $body | to json --raw)
}

# `--wrapped`: the server's own `--flags` pass through in `args`.
def --wrapped main [condition: string, command: string, ...args: string] {
  if (holds ($condition | from json)) {
    exec $command ...$args
  }

  # Read stdin with `open`, never `$in`: `$in` collects to EOF, and the client
  # waits on the `initialize` reply before sending anything else.
  open --raw /dev/stdin | lines | each {|line|
    let msg = try { $line | from json } catch { null }
    # Notifications carry no id and get no reply.
    if ($msg | describe | str starts-with "record") and ($msg.id? != null) {
      match $msg.method? {
        "initialize" => (reply $msg.id {
          result: {
            protocolVersion: ($msg.params?.protocolVersion? | default "2025-06-18")
            capabilities: {}
            serverInfo: { name: $"conditional-mcp \(($command))", version: "0" }
          }
        })
        "ping" => (reply $msg.id { result: {} })
        _ => (reply $msg.id {
          error: { code: -32601, message: $"($msg.method?): ($command) is not enabled in ($env.PWD)" }
        })
      }
    }
  } | ignore
}

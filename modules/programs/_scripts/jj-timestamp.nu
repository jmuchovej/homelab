def "main" [
  -r, --revision?: string = "::",
  filesets: list<string> = [],
]: nothing -> nothing {
  let timestamp = "%Y-%m-%dT%H:%M:%S.%3f%:z";

  let template = [
    'self.change_id()',
    '" "',
    'self.author().timestamp().format("' ++ ($timestamp) ++ '")',
  ] | str join " ++ "

  let output = jj log --no-pager --ignore-working-copy --no-graph --reversed -T $'($template)' | complete

  let changes = $"change_id timestamp\n($output.stdout | str trim)" | detect columns | each {
    |row| JJ_TIMESTAMP=$row.timestamp jj metaedit --force-rewrite -r $row.change_id
  }
}

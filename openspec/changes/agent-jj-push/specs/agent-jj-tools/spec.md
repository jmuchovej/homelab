# Spec Delta

## Purpose

Gives agents running under paseo structured jj operations, in place of shell commands, that enforce the repository's commit and publishing conventions and return each step's output to the agent.

## ADDED Requirements

### Requirement: Timestamp normalization

The `jj timestamp` command and the `jj_timestamp` agent tool SHALL set the committer timestamp of each mutable commit in a given revset to that commit's author timestamp, leaving author, description, and content unchanged.

#### Scenario: Commit with differing timestamps

- **WHEN** a mutable commit in the revset has a committer timestamp different from its author timestamp
- **THEN** after the operation its committer timestamp equals its author timestamp, and its author, description, and tree are unchanged

#### Scenario: Descendants stay normalized

- **WHEN** the revset contains a commit and one of its descendants, and both need rewriting
- **THEN** after the operation both commits have committer timestamp equal to author timestamp

#### Scenario: Already-normalized commit

- **WHEN** a commit in the revset already has equal author and committer timestamps
- **THEN** the operation does not rewrite it

#### Scenario: Immutable commits are skipped

- **WHEN** the revset includes immutable commits
- **THEN** those commits are left untouched and the operation succeeds for the mutable ones

### Requirement: Timestamp revset defaults

`jj timestamp` and `jj_timestamp` SHALL operate on the revset they are given, and SHALL default to the mutable ancestors of the working copy's parent when none is given.

#### Scenario: Explicit revset

- **WHEN** a user runs `jj timestamp -r 'xyz'`
- **THEN** only commits in `xyz` are considered

#### Scenario: No revset

- **WHEN** a user runs `jj timestamp` with no arguments
- **THEN** the commits considered are `::@- & mutable()`

### Requirement: Per-commit formatting

The `jj_fix` agent tool SHALL first run the repository's configured `jj fix` tools over a given revset (default: the mutable ancestors of the working copy), rewriting each commit with its own formatted content, and SHALL report which commits were rewritten.

#### Scenario: Unformatted content

- **WHEN** a commit in the revset contains content the formatter would change
- **THEN** that commit is rewritten with formatted content and the result names it

#### Scenario: Nothing to format

- **WHEN** every commit in the revset is already formatted
- **THEN** no commit is rewritten and the result says so

### Requirement: Runner fixes stay in the working copy

After formatting, `jj_fix` SHALL run the repository's hook runner in fix mode over the push range, and SHALL leave any changes it makes uncommitted in the working copy, returning their diff as an error result, without squashing them into any commit.

#### Scenario: Runner fixes something formatting did not

- **WHEN** the hook runner's fix mode modifies files that `jj fix` left unchanged
- **THEN** the modifications are in the working-copy commit, no other commit is rewritten by this step, and the tool returns an error result containing the diff

#### Scenario: Runner has nothing to fix

- **WHEN** the hook runner's fix mode changes nothing
- **THEN** the working copy is unchanged and the result is not an error

### Requirement: Hook runner selection

The fix and check tools SHALL use hk when the repository has `hk.pkl` or `.config/hk.pkl`, prek when it has `.pre-commit-config.yaml`, `.pre-commit-config.yml`, `prek.toml`, or `.prek.toml`, and SHALL return an error result when both kinds are present.

#### Scenario: hk repository

- **WHEN** the repository has `.config/hk.pkl` and no prek configuration
- **THEN** the tools run hk

#### Scenario: pre-commit configuration

- **WHEN** the repository has `.pre-commit-config.yaml` and no hk configuration
- **THEN** the tools run prek

#### Scenario: Ambiguous configuration

- **WHEN** the repository has both an hk and a prek configuration
- **THEN** the tool returns an error result naming both files and runs no hooks

#### Scenario: No hook configuration

- **WHEN** the repository has neither
- **THEN** the hook steps are skipped and the result says no hook runner is configured, without being an error

### Requirement: Hook check tool

The `jj_check` agent tool SHALL run the hook runner in check mode over the commits between the remote's copy of the bookmark and its tip, without modifying files or pushing, and SHALL return the runner's output whether the hooks pass or fail.

#### Scenario: Hooks pass

- **WHEN** every hook passes for the range
- **THEN** the tool returns a non-error result that includes the runner's output

#### Scenario: Hooks fail

- **WHEN** a hook fails
- **THEN** the tool returns an error result containing the failing hook's name and its output

#### Scenario: Bookmark not yet on the remote

- **WHEN** the bookmark has no remote counterpart
- **THEN** the range starts at the commits the bookmark shares with the remote's bookmarks

### Requirement: Hooks run in the checked-out workspace

The fix and check tools SHALL run hooks in the agent's own workspace, and SHALL refuse with an error result when the working copy's content differs from the tip of the bookmark being checked.

#### Scenario: Bookmark checked out

- **WHEN** the bookmark points to the working copy's parent and the working copy has no changes
- **THEN** the hooks run in the workspace

#### Scenario: Different bookmark or uncommitted work

- **WHEN** the working copy's content differs from the bookmark's tip
- **THEN** the tool returns an error result asking the agent to commit its changes or check out the bookmark, and runs no hooks

### Requirement: Repository environment

The formatting and hook steps SHALL run in the repository's development environment when the workspace defines one, so that the repository's formatter, its configuration, the hook runner, and the tools hooks call are the ones the repository pins.

#### Scenario: Workspace with a direnv environment

- **WHEN** the workspace root contains an `.envrc` and the formatter is available only inside that environment
- **THEN** `jj_fix` runs the formatter successfully

#### Scenario: Environment fails to load

- **WHEN** the environment cannot be loaded
- **THEN** the tool returns an error result containing the environment loader's output and does not run the step

### Requirement: Publishing pipeline

The `jj_push` agent tool SHALL publish a bookmark by running, in order, fixing (formatting, then runner fixes), the hook check, timestamp normalization, and the push, over the commits being pushed. It SHALL stop at the first failing stage.

#### Scenario: All stages pass

- **WHEN** fixing, hooks, and timestamping succeed for the bookmark's unpushed commits
- **THEN** the bookmark is pushed and the result lists each stage with its output and the pushed commit id

#### Scenario: Runner fixes stop the push

- **WHEN** the runner's fix mode leaves changes in the working copy
- **THEN** nothing is pushed, later stages do not run, and the result contains the diff for the agent to place

#### Scenario: Hook failure stops the push

- **WHEN** the hook check fails
- **THEN** nothing is pushed, timestamping does not run, and the tool returns an error result naming the failed stage and its output

#### Scenario: Push rejected by the remote

- **WHEN** the remote rejects the push
- **THEN** the tool returns an error result containing the push command's output

### Requirement: Pushed commits are signed

Every commit `jj_push` publishes SHALL carry a valid signature from the user's configured signing key.

#### Scenario: Unsigned commits in the push set

- **WHEN** the bookmark being pushed points to commits that are not yet signed
- **THEN** the commits that reach the remote are signed

#### Scenario: Signing unavailable

- **WHEN** the signing program fails (for example, the key agent is locked)
- **THEN** nothing is pushed and the tool returns an error result containing the signing failure

### Requirement: Push scope guardrails

`jj_push` SHALL push exactly one bookmark per call, the one the agent names, SHALL NOT push all, tracked, or deleted bookmarks in bulk, and SHALL refuse protected bookmarks.

#### Scenario: Protected bookmark

- **WHEN** an agent asks to push `main`
- **THEN** the tool returns an error result, runs no stage, and pushes nothing

#### Scenario: No bookmark named

- **WHEN** an agent calls `jj_push` without a bookmark
- **THEN** the tool defaults to the workspace's own bookmark, or returns an error result if there is none

### Requirement: Dry run

`jj_push` SHALL accept a dry-run option that runs the formatting and hook checks without rewriting commits or modifying files, reports the timestamp rewrites it would make, and shows what the push would change on the remote without pushing.

#### Scenario: Dry run

- **WHEN** an agent calls `jj_push` with dry run enabled
- **THEN** no commit is rewritten, no file is modified, nothing is pushed, and the result lists the stages' outputs and the would-be remote changes

### Requirement: Shell push is unavailable to paseo agents

Agents running under paseo SHALL be unable to push through shell commands (`jj git push`, `jj push`, `jj-hp push`, including through the repo's environment wrappers), in every harness paseo configures.

#### Scenario: Agent runs a shell push

- **WHEN** an agent under paseo runs `jj git push` in a shell
- **THEN** the harness denies the command

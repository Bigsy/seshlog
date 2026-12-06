# Seshlog

Find, search and resume your **Claude Code, Codex, opencode and Pi** sessions in IntelliJ.
Pick up an old conversation, jump to a running terminal, or continue the work in another Git worktree.

## Get started

1. Install [Seshlog from the JetBrains Marketplace](https://plugins.jetbrains.com/plugin/33850-seshlog--coding-agent-session-manager),
   or search for **Seshlog** in **Settings → Plugins → Marketplace**.
2. Open **View → Tool Windows → Seshlog**. Your saved sessions appear, grouped by project.
3. Double-click a session to resume it or jump to its running terminal. Single-click to preview
   its messages; right-click for more actions.

Requires **IntelliJ IDEA 2026.2 or newer** with the bundled Terminal plugin enabled.
Install the agent's CLI to start or resume sessions; Pi needs **0.84.2 or newer**.
If you use custom data folders or executables, set them under **Settings → Tools → Seshlog**.

### Codex terminal tracking

On macOS/Linux, open a **new local bash, zsh or fish terminal** with IntelliJ shell integration
enabled and type `codex` normally. Seshlog supplies the thread-ID title setting through an IDE-local
launcher, including for `codex resume …` and `codex fork …`. No Codex config edit is needed for
these launches. **Settings → Tools → Seshlog → Enable Codex tracking in new terminals** controls
this behavior; reopen terminal tabs after changing it.

On macOS/Linux, Codex sessions started, resumed or forked through Seshlog also get the title
setting directly, including when a custom executable bypasses the launcher.

Windows, unsupported shells, aliases/functions, full executable paths and remote sessions can
bypass automatic setup; see [setup limits and fallback configuration](docs/usage.md).

The thread-ID title lets Seshlog identify the current conversation after `/new`, `/clear`, `/resume`
or a switch through the resume picker. A shortened ID must uniquely identify an indexed thread.
Without a usable thread-ID title or a
rollout written directly by that TUI, Seshlog leaves the terminal unresolved: launch arguments,
shared-daemon files and startup timing are never used to guess its current conversation. Copy and
session navigation wait for verified identity; the terminal stays reserved during a thread switch.
Seshlog does not edit your agent configuration. See [automatic setup and limits](docs/codex-terminal-wrapper.md)
and [tracking details](docs/codex-tracking.md).

## Find your way back

- **Search your history.** Search messages, titles and paths. Use `"quoted phrases"` for exact text,
  and **Search in** to choose your messages, assistant replies or tool activity.
- **Follow your running agents.** Working, waiting and unread badges show which sessions need a look.
  Only agents running in IntelliJ terminal tabs are tracked; sessions in other terminal apps stay in the list without badges.
  Use **Next Session Needing Attention** to jump to the next unread reply.
- **Keep the list useful.** Filter by agent, project or date. Pin sessions, give them local names,
  or use **Hide Session** in the toolbar. Bring sessions back with **Undo** or **Filters → Show hidden**.
- **Read before resuming.** Preview messages or open the full conversation. Right-click to inspect
  recorded file changes or copy the latest assistant reply.

### Switch with the keyboard

Press **⌘⌥S** on macOS or **Ctrl+Alt+Shift+P** on Windows/Linux to find a session by its title,
project, path or branch. Like the tool window, it shows only this project unless **All Projects** is
on. Use **Up/Down** to select it.

**Enter** jumps to a tracked terminal and its project window. For a stopped session, it focuses
**Resume** so you can choose when to launch. Use **Left/Right** to move between **Open Worktree**
and **Resume**. Change the shortcut in **Settings → Keymap**.

### Continue in a worktree

For Claude Code and Codex sessions, right-click and choose **Open Worktree in IntelliJ** to open
that checkout, or focus its existing window.

Choose **Open Worktree and Fork Session** to start a separate conversation there with the original
history. Your original session stays available. Both conversations use the same worktree files.

When you're done with a worktree, right-click its folder and choose **Delete Worktree…**. Git removes
it only if it has no uncommitted or untracked changes. The conversations are kept, and you can hide
their sessions in the same step.

### Start an agent from a terminal

Right-click inside a terminal and choose **New Claude Code Session** (or Codex, opencode or Pi).
It opens a new tab in that terminal's current directory, falling back to the project folder, and
Seshlog tracks it like any session it starts. With more than one agent installed, they share a
**New Agent Session** submenu. Only agents whose executable is found on the IDE's PATH are offered;
untick **Show New Session in the terminal right-click menu** under an agent in
**Settings → Tools → Seshlog** to hide it. This menu needs the Reworked terminal engine.

### Add a file reference to terminal input

Select lines in a file, right-click **Seshlog: Send File and Lines to Terminal**, then add your
message in the terminal and press Enter yourself. It inserts the absolute file path and one-based
line range into the highlighted tab in this project's **Terminal** tool window. Existing
input is preserved. Selected code is not copied, and unsaved editors are labelled without saving.

The tab can run any tool or a plain shell; no registered Seshlog session is needed. The terminal
must support bracketed paste. Detached tabs and ambiguous split panes are unavailable. Assign a
shortcut in **Settings → Keymap** if desired. No separate Codex Link plugin is needed.

### Review checkout changes

Right-click a session and choose **Review Changes and Comment…**. The review opens in IntelliJ's
**Commit** tool window (or **Changes** with the classic VCS layout). Browse the native Changes tree,
open diff editor tabs and add comments from either side using the gutter or **Ctrl+Alt+Shift+K**.
Preview or copy one message containing the review across files.

Direct send supports a verified open **Codex 0.166.0** session using its existing private local
daemon on macOS, with a verified terminal-to-endpoint connection. Linux, Windows and other providers
offer copy and navigation. Changed files require a recheck; failed or uncertain sends keep your
notes. See [review usage and support limits](docs/diff-review.md).

## Screenshots

<table>
  <tr>
    <td><a href="docs/marketplace/01-hero.png"><img src="docs/marketplace/01-hero.png" alt="Open the worktree. Keep the conversation." width="360"></a></td>
    <td><a href="docs/marketplace/02-worktrees.png"><img src="docs/marketplace/02-worktrees.png" alt="Open or focus a worktree and start an independent session fork" width="360"></a></td>
  </tr>
  <tr>
    <td><a href="docs/marketplace/03-sessions.png"><img src="docs/marketplace/03-sessions.png" alt="Browse sessions from all four supported agents" width="360"></a></td>
    <td><a href="docs/marketplace/04-search.png"><img src="docs/marketplace/04-search.png" alt="Find matching conversations and resume with their context" width="360"></a></td>
  </tr>
  <tr>
    <td><a href="docs/marketplace/05-switcher.png"><img src="docs/marketplace/05-switcher.png" alt="Search across projects and switch sessions or worktrees with a keyboard shortcut" width="360"></a></td>
    <td><a href="docs/marketplace/06-review.png"><img src="docs/marketplace/06-review.png" alt="Review a native checkout diff, add comments and send one review to the selected session" width="360"></a></td>
  </tr>
</table>

Click any screenshot to view it full size.

## Your data stays local

Seshlog makes no network requests and has no telemetry. It reads your agent history without
rewriting the saved conversations.

Explicit **Send Review** hands selected comments and code excerpts to the chosen agent. That agent
may save the message and send it to its model under its normal settings. Review drafts and sent
batches stay in IDE memory until exit; Seshlog does not save their text to disk.

Search keeps an unencrypted local index of words and positions from your sessions, including tool
activity. It can reveal conversation content, so treat it as private. Raw conversation copies and
query history are not saved. You can clear or rebuild the index in **Settings → Tools → Seshlog → Search**.

Local diagnostic logs are enabled by default. Turn off **Record session diagnostics** in settings
if you don't want them. See the [usage guide](docs/usage.md#local-data-and-privacy) for storage details.

## Help and development

The [usage guide](docs/usage.md) covers search options, copying, activity badges, limitations and
troubleshooting. [Report a problem or suggest a feature](https://github.com/Bigsy/seshlog/issues).

To work on Seshlog, use **JDK 25**:

```sh
make run      # Open a sandbox IDE
make check    # Run tests
make release  # Build and check the plugin ZIP
```

To install your build, choose **Settings → Plugins → ⚙ → Install Plugin from Disk…** and select
`build/distributions/seshlog-<version>.zip`.
See [PLAN.md](PLAN.md) for current work.

[MIT license](LICENSE)

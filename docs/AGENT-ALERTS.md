# Agent alerts: notifications from the terminal

A program in an SSH session can ask the terminal for a desktop notification. Shelldon SSH turns that
into an Android notification, so a coding agent (Claude Code and the like) that has finished, or is
waiting for you to approve something, can tell you while the phone is in your pocket. This is "N1" of
[the sync and alerts plan](SYNC-PLAN.md) section 10. It needs no server and no new permission.

Status: built and unit-tested. **Not yet tried on a phone**, and the hook recipes below were not run
against a real Claude Code; check them before you rely on them.

## Turning it on

Nothing is on until you switch it on, because what a notification says is text the remote machine chose.

- **One host:** edit the host, find **Terminal alerts** under Organise: Inherit, On or Off. A host that has
  not been saved yet does not show it.
- **A folder:** long-press the folder, Edit folder, **Terminal alerts**. Hosts and folders inside follow it
  unless they choose themselves. The nearest choice wins, a host's own choice beats every folder, and
  "Inherit" shows what it amounts to right now and from which folder.
- The choice is stored on this phone only. It is not part of the host record, a backup or a sync, and the
  host editor applies it at once, without Save.
- The **Connection alerts** switch in Settings turns all of it off, and Android must allow notifications for
  the app, as for bells.

## What you get

- The notification title is always the host's nickname. The remote cannot choose it.
- The text is one plain line of at most 160 characters. Control characters, invisible and
  direction-changing characters are removed, and web addresses become `[link]`, so there is nothing to
  tap in it. Tapping the notification opens that session; **Mark seen** dismisses it.
- It is hidden on the lock screen (the lock screen shows only the app name and the counts).
- Nothing is shown while you are looking at that session. A session that is open in the app but not on
  screen does notify.
- At most 3 in a burst per session, then one more every 10 seconds; the rest are dropped. Output that
  prints a thousand of them (a `cat` of the wrong file) costs you a few notifications.
- Two Android channels, so you can set sound and pop-up separately in the system settings: **Terminal:
  waiting for you** (pops up) and **Terminal: messages** (no pop-up). Both use the phone's default
  notification sound and vibration; silent mode and Do Not Disturb apply as usual.
  Which one a message uses depends on what the program sent: the kitty protocol can mark it urgent
  (`u=2`), and that is "waiting for you". OSC 9 and 777 cannot say, so they are always "messages".
- A bell (BEL on its own) is not new: it already has its own setting. A newer alert for a session replaces
  an older one; a bell never replaces an alert; muting bells does not mute alerts.

## What it recognises

All of these end with BEL or `ESC \`, and may be split over any number of network packets.

| Sequence | From | Notes |
| --- | --- | --- |
| `ESC ] 9 ; text` | iTerm2 | Not when `text` starts with a number and a semicolon (`9;4;1;50` is a progress report from Windows Terminal and ConEmu, not a message) |
| `ESC ] 777 ; notify ; title ; body` | urxvt, VTE, Ghostty | Other `777` commands are ignored |
| `ESC ] 99 ; metadata ; text` | kitty | Titles and bodies only. Chunks (`d=0`), base64 text (`e=1`) and urgency (`u=2`) work. Icons, buttons, closing and queries are ignored, and nothing is ever answered, so a program cannot make the app write into your session |

Anything else (including OSC 52, hyperlinks and images) is not touched by this feature.

## tmux

tmux swallows these sequences unless the program wraps them in its passthrough, and tmux forwards the
wrapper only when it is allowed to:

```
# ~/.tmux.conf
set -g allow-passthrough on
```

The wrapper is `ESC P tmux ; <the sequence with every ESC doubled> ESC \`. Shelldon unwraps one level of
it. GNU screen is not supported.

## Trying it

In a session to a host that has Terminal alerts on, and with the app in the background (or another
session on screen):

```sh
printf '\033]9;Build finished\007'
printf '\033]777;notify;Claude Code;Needs your permission\007'
printf '\033]99;i=1:u=2;Waiting for you\033\\'
# inside tmux:
printf '\033Ptmux;\033\033]9;Hello from tmux\007\033\\'
```

## Recipes (not run against the real thing)

Claude Code runs a command when a hook fires; the command's output is not a terminal, so the
escape sequence has to go to `/dev/tty`. Check the current hooks documentation, because event and
matcher names change. The `Notification` event with the matchers `permission_prompt` and `idle_prompt`,
and the `Stop` event, are the ones that matter over SSH.

`~/.claude/hooks/shelldon-notify.sh` (then `chmod +x`):

```sh
#!/bin/sh
# Usage: shelldon-notify.sh "text" [urgent]
# Control characters are removed first, so the text cannot end the sequence early.
text=$(printf '%s' "$1" | tr -d '\000-\037\177')
if [ -n "$TMUX" ]; then
  if [ "$2" = urgent ]; then
    printf '\033Ptmux;\033\033]99;i=1:u=2;%s\033\033\\\033\\' "$text" > /dev/tty
  else
    printf '\033Ptmux;\033\033]9;%s\007\033\\' "$text" > /dev/tty
  fi
else
  if [ "$2" = urgent ]; then
    printf '\033]99;i=1:u=2;%s\033\\' "$text" > /dev/tty
  else
    printf '\033]9;%s\007' "$text" > /dev/tty
  fi
fi
```

`~/.claude/settings.json` (merge it into what is there):

```json
{
  "hooks": {
    "Notification": [
      {
        "matcher": "permission_prompt",
        "hooks": [{ "type": "command", "command": "~/.claude/hooks/shelldon-notify.sh 'Claude is waiting for you' urgent" }]
      },
      {
        "matcher": "idle_prompt",
        "hooks": [{ "type": "command", "command": "~/.claude/hooks/shelldon-notify.sh 'Claude is idle'" }]
      }
    ],
    "Stop": [
      {
        "hooks": [{ "type": "command", "command": "~/.claude/hooks/shelldon-notify.sh 'Claude finished'" }]
      }
    ]
  }
}
```

Claude Code also has its own terminal notification setting (`preferredNotifChannel`). It picks the
sequence from the terminal it detects (`TERM_PROGRAM`), and an SSH session does not carry that, so do not
count on it over SSH; the hook above does not depend on it.

## What it cannot do

- **It needs the connection.** If the phone is asleep, the network dropped, or Android stopped the
  session, nothing arrives; the agent may be fine, running in tmux. Telling you about a session that is
  gone needs a server that pushes (the plan's N2 and N3, not built).
- **The text is the remote's.** A hostile or compromised server can show any one line, under the name of
  a host you switched alerts on for, for example "Your session expired, reconnect". That is why it is off
  by default and per host, why links are removed and why the lock screen shows nothing. Turn it on for
  machines you trust, and treat a notification as a hint to look, not as an instruction.
- It does not watch a quiet session and guess that it is waiting. Only a program that asks for a
  notification gets one.

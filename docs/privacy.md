# Infusion Privacy Policy

_Effective 30 December 2026. [Version française](confidentialite.md)_

Infusion is an independent, unofficial Android app published by TheWorms for the BRU Maker One tea machine. This policy
covers every version of it, on Google Play (`fr.theworms.infusion`) and on GitHub.

## In short

**Infusion collects no data.** No account, no analytics, no ads, no trackers, no crash reports. Nothing is sent to
TheWorms, and nothing is sold or shared.

## What stays on your phone

- your teas, favourites, notes and the photos you choose;
- your settings, the brew in progress and the timer;
- your machine's name, Bluetooth address and version, to reconnect to it;
- a number drawn at random for this installation (see "Bluetooth");
- a copy of the public tea database.

All of it sits in the app's private storage, protected by Android, and is not included in online phone backups. Android may
copy it if you transfer your apps directly to a new phone.

**Backup**: if you tap "Back up", the app writes a file where you choose, with your teas, your notes, their photos and your
options, but not your machine's name, address or version. This file is not encrypted, and you decide where it goes: kept in an online
storage, it follows that service's rules. The app sends it nowhere. Removing Infusion does not delete it.

**Deleting it**: delete a tea in the app, or uninstall Infusion to erase everything. Teas already sent to the machine stay
on it; manage them in the Machine tab before uninstalling. Apart from your own backups, there is no other copy, so there is
nothing to request from the publisher.

## Bluetooth

The app looks for your tea machine and talks to it, and to no other device. It sends the machine the settings and names
of your teas, the time, the language, the units and the name you give it. Recent machines also receive, with every brew or
timer, a number drawn at random for this installation: it says nothing about you or your phone. The app does not use your
location and does not derive it from Bluetooth.

## Internet

| When | Address | Why |
|---|---|---|
| when the app opens, and on "Check" | `raw.githubusercontent.com` | read the public tea database |
| when you look up a tea in the database, on "Check", and when the app opens if the database has changed or some photos are still to be checked | `raw.githubusercontent.com` | download or check the photos of your teas that come from it |
| GitHub version only | `api.github.com`, `github.com` and GitHub's download address | look for and download updates |

The Google Play version does not look for updates itself: Google Play does that.

Like any website, GitHub then sees the phone's Internet (IP) address and the file requested, and applies
[its own policy](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement). The app adds
nothing about you: not your list, your notes or your photos. The exchanges are encrypted (HTTPS).

## Permissions

- **Nearby devices** (Bluetooth): find the machine and talk to it;
- **Notifications**: follow the brew, tell you when your tea is ready or when the database has new teas. Optional;
- **Foreground service**: keep the connection to the machine during a brew, with the app closed;
- **Internet**: the tea database, see above;
- **Vibration**: signal a request from the machine or a brew that fails, adjustable in the Machine tab;
- **Install updates**: GitHub version only.

Your photos and your backups go through Android's own picker: the app only sees the file you choose.

## Children

Infusion is not aimed at children and collects no data about anyone.

## Changes

Any change is published here, with its date. The full history is visible on GitHub.

## Contact

A question or a request: [open an issue on GitHub](https://github.com/TheWorms/bru-tea/issues/new). It is public: do not
write anything personal there.

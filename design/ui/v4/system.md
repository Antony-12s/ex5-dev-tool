# System page (v4)

Files: `system.html/.png`. No dialogs: the page has none today and needs none.

Layout: page header (title + one status sentence) and three cards. Processor (left, main card, one big 60 s
graph), Memory and storage (right top), Graphics and network (right bottom). Graph lines are neutral light grey
(rule 6: blue only for actions and selection); red stays only for the low-storage warning.

## Every function and where it lives now

| Function today (screenshot + `buildSystemPage` / `paintSystem` / `SysStats`) | v4 location |
|---|---|
| HEAD UNIT card: product (`Build.PRODUCT`), hardware, e245 tag, Android + SDK | Proposed move to About (it already shows product, model, Android/SDK); if kept here, Processor › Details |
| Uptime | Header sentence "Up 1 h 48 min · …" |
| "● Live · 1 s" / "Starting root stats…" / "Root stats: <error> · n/a" | Header sentence: "all readings live, updated every second" / "Starting…" / "Could not read system stats · Retry" (rule 9) |
| CPU total %, temperature, core count, 60 s graph, "sample history" label | Processor card: 61 % at 44 px, "in use · 64 °C · 6 cores", one large graph with "60 s ago … now" axis (replaces the "sample history" label) |
| 6 core tiles, each % + current GHz + its own 60 s graph | 6 compact cells: core name, %, bar, GHz. The per-core graphs go behind Processor › Details |
| Core caption ("Cores 0-3 up to 2.1 GHz · cores 4-5 up to 1.6 GHz") | Processor › Details |
| GPU tile: name (Mali-G76), util %, current MHz, graph with graphics + compute lines, compute %, temp, max MHz | Visible: GPU %, temperature, one sparkline (graphics). Details: name, current/max MHz, compute % and its line |
| Shader cores squares + "10 enabled" | Graphics and network › Details |
| RAM: used / total GB, %, 60 s graph, available | Memory: "6.0 of 11.6 GB used", "5.5 GB free", bar. % and the 60 s graph → Details (RAM barely moves within a minute) |
| Storage (user data): used / total, %, bar, free, shared-storage line, low warning (red border + "Only X GB free · large copies may fail") | Storage: "9.4 of 16.4 GB used", "7.0 GB free", bar. Low: bar and value turn red, header sentence becomes "Storage almost full · 1.2 GB free". Shared-storage line → Details |
| Network: interface label, ↓ / ↑ rate, graph, legend, scale | "Network · Wi-Fi", ↓ 541 KB/s ↑ 576 KB/s at 28 px, sparkline with a down / up legend. Interface name (wlan0) and graph scale → Details |

Sampling rules are unchanged: sample only while the page is open, keep 60 s in memory, "n/a" for anything unreadable,
gaps instead of fake lines.

## What got simpler

- 13 framed boxes (head card, CPU card, 6 core tiles, GPU / RAM / Storage / Network tiles, right card) became 3 cards.
- 10 graphs became 3 (CPU, GPU, network); the big CPU graph is the one focal element.
- Per-core detail stays visible as 6 plain numbers with bars; the per-core graphs are one tap away.
- Hardware strings, GPU internals, interface name and graph scale moved to Details.
- One header sentence carries uptime and live state; the separate head-unit card is gone.

## Open questions for the owner

1. Per-core graphs behind Details: OK? They were part of the approved `system-G-net` mock.
2. Move product / hardware / Android / SDK to About only (it already shows them)?
3. Graph colour: neutral grey as drawn (rule 6), or blue as in the app today?
4. RAM: a bar is enough, or keep the 60 s RAM graph visible?
5. Should the header sentence also warn on heat (for example CPU over 85 °C in amber)? No temperature threshold
   exists in the code today; low storage is the only warning.
6. The canvas is 1280x800, but the car's app window is about 1280x670. The page was checked at 670 px too: nothing
   clips; the graphs get shorter.

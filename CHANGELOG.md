# Changelog

Everything worth knowing between releases. Dates are the day the version was finished.

## 1.2.0

### Added

- **Buy orders (挂单).** Post what you want and what you will pay for it. The reward leaves your wallet
  the moment you post, and goes to whoever delivers — so there is no moment at which the same money
  could be spent twice. Orders page past the grid's thirty-six cells, group the same item together with
  the biggest reward first, and answer to the market's own search box by item name in either language.
  An order nobody takes is taken down after a day and its reward returned, offline poster included. An
  order somebody is holding is left alone until they hand it back or log out.
- **Homes.** `/sethome` marks where you stand, `/home` travels there, six per player. Five seconds of
  countdown, counted on the server, cancelled by moving more than half a block — with the seconds
  announced in chat so a player travelling by command is not left guessing.
- The market grid turns between the listings and the orders with a pager beside it, and shows your own
  orders on the Mine tab and on the sell tab's second page.

### Changed

- The sell tab has two pages: sell something, or ask for something.
- The source is reorganised so addons have somewhere to stand: `api/` is stable and documented, and
  `core/`, `feature/` and `internal/` may change. Every package says what it is, in both languages.
- **The network protocol is version 6.** A client and a server must run the same jar: the mod refuses a
  mismatch rather than letting two versions misread each other's packets.

### Fixed

- Bank deposits that had accrued less than a whole day paid nothing, silently. The arithmetic was right
  and the stamps were not, so the timestamps repair themselves on first use and the working is logged.
- Several windows drew a tab's form underneath another tab's contents, or left widgets behind when the
  page turned. The layout audit now draws every window and reports both.

### Configuration

Three new keys, all documented in the guide:

| Key | Default | |
|---|---|---|
| `homeMaxCount` | `6` | How many homes a player may have |
| `homeTeleportSeconds` | `5` | Countdown before a home teleport |
| `orderExpiryHours` | `24` | Hours before an untaken order comes down |

## 1.0.0

First release. The shared marketplace, the server shop, the built-in economy, auctions, mail, player
trades, check-in, teleport requests, PvP duels, the bank, rankings, the trade log, the blacklist, VIP
and titles.

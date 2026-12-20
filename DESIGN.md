# DESIGN.md — Al Jazeera design system (dark polarity) applied to AnyFilm iOS

> Source: getdesign.md catalog `aljazeera` (free). The original system is a flat-white
> news surface with a dark "network pages" polarity. **This project uses the dark
> polarity**: near-black canvas, mist text, orange kept for identity only.

## Colors

| Token | Hex | Role |
|---|---|---|
| primary (Jazeera Orange) | `#fa9000` | Identity only: logo block + section-eyebrow bar. Never a button or link fill. |
| live-red | `#c31833` | LIVE badges, breaking band, live dots. Nothing else. |
| ink | `#000000` | Black pill fills (light polarity text) |
| charcoal | `#333333` | Body text (light surfaces) |
| slate | `#595959` | Secondary text on light, big numerals |
| canvas | `#ffffff` | Paper (light polarity only) |
| soft | `#f0f0f0` | Newsletter card (light) |
| hairline | `#d8d8d8` | Rules (light) |
| silver | `#bebebe` | Timeline rail, secondary text on dark |
| indigo | `#272967` | Network hero panels |
| night-navy | `#100e2f` | Network utility strip |
| network-canvas | `#181818` | **App canvas (dark)** |
| gold | `#dba200` | Network rules |
| amber | `#ffa000` | Active nav links (network) |
| select-gold | `#ffc500` | Heavy 3px control border |
| rail-teal | `#00cbca` | Section rail (sports) |
| rail-red | `#bc0000` | Section rail (news) |
| mist | `#dddddd` | **Primary text on dark** |
| graphite | `#323232` | **Rules / dividers on dark** |

## Typography (Roboto)

| Token | Size | Weight | Line height |
|---|---|---|---|
| headline-xl | 40px | 700 | 1.2 |
| headline-lg | 32px | 700 | 1.25 |
| headline-md | 24px | 700 | 1.3 |
| headline-sm | 18px | 700 | 1.35 |
| section-eyebrow | 24px | 300 | 1.2 (uppercase) |
| label-black | 14px | 900 | 1 |
| body | 16px | 400 | 1.5 |
| body-sm | 14px | 400 | 1.45 |
| caption | 12px | 400 | 1.4 |
| button | 16px | 400 | 1 |

Hierarchy is carried by weight (300 ↔ 900 spread), not color.

## Radius

`xs 2 · sm 4 · md 10 · lg 18 · xl 22 · full 9999`

Editorial imagery/badges near-square (2–10); every control is a capsule (18–22, full for icons).
Article photography is **square-cornered**; carousels/thumbs use `md`.

## Spacing

8px base: `xxs 2 · xs 4 · sm 8 · md 12 · lg 16 · xl 20 · xxl 24 · huge 30`

## Components

- **Masthead**: orange logo block + wordmark, LIVE badge, compact pill action.
- **Section eyebrow lockup**: 8px orange bar flush against a 300-weight uppercase slate label.
- **Live badge / breaking band / live strip**: red-only live apparatus.
- **Pill buttons**: compact black pills (`lg` radius) in light polarity; **inverted to mist fill with ink text** on dark. Mini pills are `full` radius.
- **News card**: no fill, no border; square image + headline + caption metadata.
- **Most popular row**: oversized slate numeral + headline-sm, divided by hairlines.
- **Newsletter card**: `soft` panel in light polarity → `surface-dark` panel on dark.
- **Section rails**: teal/crimson vertical bars labeling sections.
- **Network hero panel**: indigo panel with white display type.

## Do / Don't

- ✅ Keep orange for identity (logo block, eyebrow bar); actions stay quiet pills.
- ✅ Reserve live-red strictly for live/breaking state.
- ✅ Flat surfaces: hairline rules and type weight, never shadows or gradients.
- ✅ On dark, use the network jewelry: gold rules, amber active links, indigo panels.
- ❌ Don't fill buttons or links with orange.
- ❌ Don't round article photography.
- ❌ Don't mix gold/amber/indigo into the news surface, or the orange eyebrow system into corporate surfaces.
- ❌ Don't introduce accent hues beyond orange, live-red, and the network gold/teal/crimson rails.

## Implementation notes

- Compose Multiplatform, dark polarity only (no light theme toggle yet).
- Roboto is the target typeface; static Roboto TTFs are not bundled yet, so the
  platform sans (SF Pro on iOS) is used with the exact sizes/weights above.
- Tokens live in `composeApp/src/commonMain/kotlin/com/anyfilm/app/theme/`.

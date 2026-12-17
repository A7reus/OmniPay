# Design

OmniPay uses **Material 3 Expressive** through Compose Material 3 1.5. The theme is in `ui/theme/`, the shared components in `ui/components/`. Use those before adding a new one.

## Rules we follow

- **One main thing per screen.** It gets the strongest colour and the largest type: the balance on Home, the amount in a payment, the mic in the assistant.
- **Colour roles only,** never a fixed colour. The scheme comes from `docs/material-theme.json`, in standard, medium and high contrast. The phone's wallpaper colours aren't used.
- **Tone instead of shadow.** Pages are `surfaceContainer` (`pageColor`), and cards and rows on them are `surfaceBright` (`cardColor`). Only the floating mic has a shadow.
- **Never colour alone.** Errors and warnings have an icon and words.
- **Material's own shape scale** (4, 8, 12, 16, 20, 28, 32, 48 dp). Its decorative shapes, such as the cookie and clover, are for icons, the mascot and big moments, not for text.
- **Movement uses the theme's springs** (`MaterialTheme.motionScheme`): spatial ones for size and place, effects ones for colour and fading.
- **Emphasized text styles** are for amounts, headlines and what is selected or new.

## What to use

| For | Use | Material component |
|---|---|---|
| Main action | `PrimaryButton` | Medium filled button, changes shape when pressed |
| Other actions | `SecondaryButton`, `PlainButton` | Tonal and text buttons |
| Yes or no | `YesNo` | Button group |
| One of a few | `Choice` | Connected button group |
| Lists and settings | `ListGroup`, `ListRow`, `ActionRow`, `Toggle`, `ControlRow` | Segmented list |
| Screen frame | `OmniScaffold(tall = …)` | Medium flexible app bar for lists, small one for tasks |
| Tabs | `OmniNavGraph` | Short navigation bar |
| Mic | `MicFab`, `BigMic` | Medium extended floating button |
| Waiting | `LoadingIndicator`, or `loading = true` on a button | Loading indicator |
| Steps | `StepProgress` | Wavy progress indicator |

## Where we differ, and why

- **Taller lines and slightly larger body text** than Material's type scale, because Bangla vowel signs and joined letters get cut off otherwise.
- **Fixed brand colours** instead of colours from the wallpaper.

## Voice before sight

Someone who can't see the screen can't be told by text how to start talking. So:

1. The app speaks first, and the first screen opens the mic by itself.
2. Holding **volume-up** opens the mic anywhere (`MainActivity.onKeyLongPress`, then `UiEvent.Speak`). Everyone can find that button by touch, it exists on every phone, and it can't be pressed on the wrong screen.
3. In accessibility mode the mic opens after every greeting and answer.

We didn't build a wake word. It would keep a banking app's mic on all the time, use battery, and need a Bangla model that Android doesn't have. Both volume buttons together are Android's own accessibility shortcut, so we use one.

While OmniPay checks who someone is, the button gives spoken help instead of opening the mic, so nobody says their PIN out loud.

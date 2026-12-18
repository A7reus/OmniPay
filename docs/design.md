# Design

OmniPay uses **Material 3 Expressive** through Compose Material 3 1.5. The theme is in `ui/theme/`, the shared components in `ui/components/`. Use those before adding a new one.

## Rules we follow

- **One main thing per screen.** It gets the strongest colour and the largest type: the balance on Home, the amount in a payment, the mic in the assistant.
- **Colour roles only,** never a fixed colour. The scheme comes from `docs/material-theme.json`, in standard, medium and high contrast, with separate ones for each kind of colour vision. The phone's wallpaper colours aren't used.
- **Tone instead of shadow.** Pages are `surfaceContainer` (`pageColor`), and cards and rows on them are `surfaceBright` (`cardColor`). Only the floating mic has a shadow.
- **Never colour alone.** Errors and warnings have an icon and words.
- **Material's own shape scale** (4, 8, 12, 16, 20, 28, 32, 48 dp). Its decorative shapes, such as the cookie and clover, are for icons, the mascot and big moments, not for text.
- **Everything that can be pressed moves,** with the theme's springs (`MaterialTheme.motionScheme`): spatial ones for size and place, effects ones for colour and fading. See [Movement](#movement).
- **Only the balance on Home is hidden by default.** See [The hidden balance](#the-hidden-balance).
- **Emphasized text styles** are for amounts, headlines and what is selected or new.

## What to use

| For | Use | Material component |
|---|---|---|
| Main action | `PrimaryButton` | Medium filled button, changes shape when pressed |
| Other actions | `SecondaryButton`, `PlainButton` | Tonal and text buttons |
| Yes or no | `YesNo` | Button group |
| One of a few | `Choice` | Connected button group |
| Lists and settings | `ListGroup`, `ListRow`, `ActionRow`, `Toggle`, `ControlRow` | Segmented list |
| Screen frame | `OmniScaffold(tall = …)` | Medium flexible app bar for lists, small one for tasks, one row with a large title for tabs without icons |
| Tabs | `OmniNavGraph` | Short navigation bar |
| Mic | `MicFab`, `BigMic` | Small (56 dp) extended floating button; an 80 dp shape in the assistant. With the voice off, the button shows a keyboard and "Ask" |
| AI agent request | `AgentRequestCard` | Secondary-container card with the spoken text and `YesNo`; the same in the assistant and on the AI agent page |
| Icon buttons | `RoundButton`, `TonalRoundButton` | Icon buttons, change shape when pressed |
| Filters | `PickChip` | Filter chip with a tick |
| Mic icon | `MicIcon` | Material Symbols' outlined mic. The filled one looked heavy |
| Waiting | `Loading`, or `loading = true` on a button | Loading indicator |
| Steps | `StepProgress` | Wavy progress indicator |

## Movement

- Give every control `rememberTouch()` as its interaction source; the shared components already do. A quick tap is over in about 50 ms, before a spring has moved anything, so it keeps the control looking pressed for 160 ms. The tap itself isn't delayed.
- Controls without a changing shape get `Modifier.bouncy(touch)`. Controls side by side go in a `SpringRow`: the pressed one grows and its neighbours make room.
- **Reduced motion** comes from Settings or from the phone. Then the theme's spatial springs jump to the end, screens only fade, and progress indicators are plain. New code that loops, slides or scrolls by itself must check `LocalReducedMotion`. The voice bars still move, because they show that the app hears something.

## Colour vision

`tools/generate_color_vision.py` makes a full scheme for each kind, with Material's own recipe and different source colours for the three that carry meaning:

| Sight | Main | Careful | Danger |
|---|---|---|---|
| Protanopia, deuteranopia (red-weak, green-weak) | Blue | Teal | Orange |
| Tritanopia (blue-weak) | Teal | Yellow-green | Red |
| Achromatopsia (no colour) | Grey, told apart by lightness | | Black on light, white on dark |

`ColorVisionTest` simulates each kind of sight (Machado and others, 2009) and checks that the three stay apart, better than in the standard scheme, and that text has a contrast of at least 4.5:1. It hasn't been tried by colour-blind people yet.

## The hidden balance

Only the big balance card on Home hides its amount (`UiController.moneyShown`). Notifications, Activity and payments always show theirs: hiding them looked broken and helped little. The card shows a slider instead of dots: drag the handle to the far end to show the balance; let go early and it springs back. A tap, or TalkBack's double-tap, does the same, so nobody has to drag. An eye-off button hides it again, and so does leaving or locking the app. The automatic screen description says "hidden" too. Answers from the assistant are always complete, because someone asked.

## Where we differ, and why

- **Taller lines and slightly larger body text** than Material's type scale, because Bangla vowel signs and joined letters get cut off otherwise.
- **Fixed brand colours** instead of colours from the wallpaper.

## Voice before sight

Someone who can't see the screen can't be told by text how to start talking. So:

1. The app speaks first, and the first screen opens the mic by itself.
2. Holding **volume-up** opens the mic anywhere (`MainActivity.onKeyLongPress`, then `UiEvent.Speak`). Everyone can find that button by touch, it exists on every phone, and it can't be pressed on the wrong screen.
3. In accessibility mode the mic opens after every greeting and answer.
4. The voice can be turned off, at sign-up or in Settings, for people who'd rather read and type. Holding volume-up still works then: it turns the voice back on and says so, so a blind user can't be locked out by someone else's choice.

Anything that needs an answer while the user isn't looking, such as an AI app's request, opens the assistant and is read aloud, so "yes", "okay" or "no" answers it. Permissions OmniPay asks for (mic, camera, contacts) are explained out loud first, with where to tap.

We didn't build a wake word. It would keep a banking app's mic on all the time, use battery, and need a Bangla model that Android doesn't have. Both volume buttons together are Android's own accessibility shortcut, so we use one.

Every button has a matching assistant tool, and both run the same code (`ToolExecutor`, `OwnerActions`). A new button without a tool is a bug.

While OmniPay checks who someone is, the key doesn't open the mic, so nobody says their PIN out loud. It tries the face again, or the fingerprint. During the face scan it swaps the gesture. The spoken hints say so.

Tools that leave the app (the dialer, the phone's settings, the photo picker) wait until the spoken answer has finished, because leaving cuts it off.

# Kanakku

Kanakku (കണക്ക്, "accounts") is a voice-first expense tracker for Android. You tap the mic, say what you spent, and it lands on the right day. The look is soft and calm: pastel grounds, dark ink, and big rounded shapes like coins and pebbles.

## Colour

- **Grounds:** `background` behind everything, `surface` for cards and sheets, `surface-sunk` for inputs.
- **Text:** `ink` for amounts and titles, `ink-muted` for dates and payees.
- **Brand:** `mint` is the brand ground (mic button, icon, selected tab). `mint-strong` is the one colour for actions: buttons, links, the focus ring.
- **Accents:** `lavender` for voice, `peach` for warnings and import, `butter` for money markers and the offline badge. Each has a `-strong` partner for text on it.
- **Money signs:** `positive` and `negative` only for net and credit/debit amounts, always with a + or − sign so colour is never the only cue.
- **Categories:** eleven `cat-*` pastels for donut slices and chips. Chip text is `ink` in light mode and `background` in dark mode. People can recolour categories; these are the defaults.

Dark mode is not a plain inversion. Grounds go to a deep green-grey, containers become muted mid-tones, and the `-strong` colours become light pastels so they still read at 4.5:1.

## Type

`display` (Manrope) for amounts only, with tabular numerals. `sans` (Inter) for everything else. `malayalam` (Noto Sans Malayalam) for Malayalam text and the icon wordmark.

## Shape

Large radii everywhere: 20px cards, 32px sheets, the mic as a full disc. No shadows: cards separate by ground colour and an `outline` hairline.

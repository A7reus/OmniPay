# Visual asset specifications

These images are Android `drawable-nodpi` resources. The supplied transparent PNGs were converted to alpha-preserving WebP for the app.

## Shared art direction

- **Brand green:** `#296A48`
- **Deep green:** `#085231`
- **Mint:** `#AEF2C6`
- **Light app surface:** `#F6FBF4`
- **Blue teal accent:** `#3B6471`
- Keep backgrounds transparent so the art can sit on light and dark app surfaces.
- Use soft, rounded, tactile 3D forms and gentle shadows, consistent with the existing mascot at `app/src/main/res/drawable/omnipay_mascot.png`.
- Keep the existing mascot artwork unchanged. Do not ask the image model to recreate or modify its face or dollar-sign eyes.
- Do not bake any text, words, Bangla letters, numbers, currency symbols, UI controls, brands or logos into the images.
- Keep the main subject inside the middle 80% of the canvas so it survives resizing and clipping.

| Asset | Generation canvas | App display size | Proposed output |
| --- | --- | --- | --- |
| Welcome hero | 1536 × 1024 px, 3:2 landscape | 288 × 192 dp, fit without cropping | `app/src/main/res/drawable-nodpi/omnipay_welcome_hero.webp` |
| Store cover | 1536 × 1024 px, 3:2 landscape | Full content width, 172 dp high, center-cropped to a wide banner | `app/src/main/res/drawable-nodpi/omnipay_store_cover.webp` |
| Empty-state art | 1254 × 1254 px, square | 128 × 128 dp, matching the current shared empty-state mascot | `app/src/main/res/drawable-nodpi/omnipay_empty_state.webp` |

The welcome size is based on the current 160 dp mascot placement. The empty-state size follows its current 128 dp mascot. For the Store cover, keep the important objects in the center horizontal band because the 3:2 source will be cropped to a wide banner. There should be no full-screen bitmap background: the app's theme already supplies accessible light, dark and contrast-aware surfaces.

## 1. Welcome hero

**Use case:** `stylized-concept`  
**Placement:** welcome screen, replacing the large mascot illustration above the sign-up and login actions. Keep the existing mascot elsewhere as a separate brand mark.  
**Canvas:** supplied at 1536 × 1024 px, 3:2 landscape, transparent WebP, sRGB.  
**Reference:** use `app/src/main/res/drawable/omnipay_mascot.png` only for palette and soft material style. Do not reproduce the mascot in the generated art.

**Complete prompt:**

> Use case: stylized-concept. Asset type: Android mobile app welcome hero illustration. Primary request: create one polished, friendly 3D editorial illustration for a mobile banking app used in Bangladesh. Scene/backdrop: transparent background; no panel, frame or scenery. Subject: one Bangladeshi young adult in modest everyday clothing, calmly checking a smartphone; show the person from the waist up, with a simple blank phone screen. Style/medium: soft rounded tactile 3D forms and gentle shadows, matching the supplied OmniPay mascot reference's material finish and palette; the mascot itself must not appear. Composition/framing: 3:2 landscape, person and phone centered, ample transparent margin, silhouette readable at 288 × 192 dp; no important detail within 10% of the canvas edges. Lighting/mood: soft studio light, calm, welcoming and trustworthy. Color palette: use brand green `#296A48`, deep green `#085231`, mint `#AEF2C6`, light app surface `#F6FBF4`, and blue teal `#3B6471`; keep skin tones natural and the palette restrained. Materials/textures: smooth matte ceramic-like clothing and softly reflective phone glass, subtle shadows. Text (verbatim): none. Constraints: transparent alpha, sRGB, no more than one person, no mascot, no text anywhere on the phone. Avoid: letters, Bangla script, numbers, currency symbols, dollar signs, logos, brands, charts, UI mockups, extra hands or fingers, watermark, border, opaque background.

## 2. Store cover

**Use case:** `product-mockup`  
**Placement:** Store catalogue header above the sample-vendor explanation. Put it inside a rounded surface-colored container.  
**Canvas:** supplied at 1536 × 1024 px, 3:2 landscape, transparent WebP, sRGB.  
**Reference:** use `app/src/main/res/drawable/omnipay_mascot.png` for palette and finish only; don't include or redraw the mascot.

**Complete prompt:**

> Use case: product-mockup. Asset type: wide Android app catalogue cover illustration for a Bangladeshi digital wallet. Primary request: make a clean, appealing still life that suggests the sample services available in a mobile wallet. Scene/backdrop: transparent background; no panel, frame or environment. Subject: one unbranded bus ticket, one blank voucher card, one modern smartphone with a blank screen, and one simple game controller. Style/medium: softly rounded 3D illustration with the tactile finish and colors of the supplied OmniPay mascot reference; do not include the mascot. Composition/framing: 3:2 landscape source, arranged in one low horizontal group across the center; leave the top and bottom 20% mostly empty so the image can be center-cropped to a 2.3:1 banner. Keep each object distinct and readable at about 328 × 140 dp. Lighting/mood: soft studio light, tidy, warm and reassuring. Color palette: brand green `#296A48`, deep green `#085231`, mint `#AEF2C6`, light app surface `#F6FBF4`, and blue teal `#3B6471`; use restrained natural accents. Materials/textures: matte paper, smooth molded controller and subtle glass reflections. Text (verbatim): none. Constraints: transparent alpha, sRGB, blank ticket and voucher faces, blank phone screen, no real-world brands. Avoid: all text, Bangla letters, numbers, prices, currency symbols, dollar signs, logos, watermarks, extra objects, border, opaque background.

## 3. Empty-state illustration

**Use case:** `stylized-concept`  
**Placement:** shared empty-state component, including My Purchases, replacing the current 128 dp mascot image.  
**Canvas:** supplied at 1254 × 1254 px, square, transparent WebP, sRGB.  
**Reference:** use `app/src/main/res/drawable/omnipay_mascot.png` for palette and material style only; don't redraw or include it.

**Complete prompt:**

> Use case: stylized-concept. Asset type: compact Android mobile banking empty-state illustration. Primary request: make an inviting image that suggests a user has not made any purchases yet. Scene/backdrop: transparent background; no panel, frame or scenery. Subject: a small, neat stack of one blank receipt folder and one simple blank ticket, with one mint-colored sparkle shape to suggest a fresh start. Style/medium: soft rounded 3D illustration with gentle shadows and the material finish of the supplied OmniPay mascot reference; no character or mascot. Composition/framing: square canvas, centered object group with generous transparent margins, simple silhouette readable at 128 × 128 dp. Lighting/mood: soft studio light, friendly and reassuring, never disappointed. Color palette: brand green `#296A48`, deep green `#085231`, mint `#AEF2C6`, light app surface `#F6FBF4`, and blue teal `#3B6471`. Materials/textures: matte paper and smooth rounded accents, subtle shadows. Text (verbatim): none. Constraints: transparent alpha, sRGB, blank paper surfaces. Avoid: words, Bangla script, numbers, currency symbols, dollar signs, people, logos, brands, UI, watermark, border, opaque background.

## Generation and integration order

1. Generate the welcome hero, inspect it at its intended display size, then integrate it on the welcome page.
2. Generate the Store cover, inspect the wide center crop, then add it to the Store catalogue header.
3. Generate the empty-state art, inspect it at 128 dp, then connect it to the shared empty-state component.

The three images are now in their proposed resource paths and are used by the welcome page, Store catalogue and shared empty-state component.

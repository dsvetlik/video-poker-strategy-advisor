# Icon Generation Instructions

This file contains instructions for generating PNG launcher icons from the vector drawables created for the Video Poker Strategy Advisor app.

## Required Icon Sizes

| Density | ic_launcher.png | ic_launcher_round.png |
|---------|-----------------|----------------------|
| mdpi    | 48x48 px        | 48x48 px             |
| hdpi    | 72x72 px        | 72x72 px             |
| xhdpi   | 96x96 px        | 96x96 px             |
| xxhdpi  | 144x144 px      | 144x144 px           |
| xxxhdpi | 192x192 px      | 192x192 px           |

## Method 1: Using Android Studio

1. Right-click on `app` in the Project view
2. Select "New" > "Image Asset"
3. Choose "Launcher Icons (Adaptive and Legacy)"
4. Set Foreground Layer to the vector drawable `ic_launcher_foreground`
5. Set Background Layer to the vector drawable `ic_launcher_background`
6. Click "Next" and "Finish"

## Method 2: Manual Creation

The vector drawables are designed to be:
- Background: Green felt casino table (#0F7B0F)
- Foreground: White playing card with Ace of Spades design
- Card has rounded corners and subtle shadow
- Spade symbol in center with "A" in corner

## Current Status

✅ Created adaptive icon XML files for Android 8.0+ (API 26+)
✅ Created vector drawable foreground and background
⏳ Need to generate PNG files for legacy Android versions

## Next Steps

1. Use Android Studio's Image Asset Studio to generate PNG files
2. Or manually create PNG files at the specified sizes
3. Ensure all mipmap folders contain the required PNG files
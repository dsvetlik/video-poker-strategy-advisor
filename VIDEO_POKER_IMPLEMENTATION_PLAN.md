review 
# Video Poker Strategy Advisor - Implementation Plan

## Project Overview
An Android application that uses image recognition to analyze video poker hands and provide optimal play recommendations. Users take a photo of their video poker screen, and the app identifies the cards and suggests which ones to hold for maximum expected value.

## Technology Stack
- **Platform**: Android (Native)
- **Language**: Kotlin
- **IDE**: Android Studio
- **Camera**: CameraX
- **Image Recognition**: Google ML Kit (on-device, free)
- **Architecture**: MVVM with Repository pattern
- **Min SDK**: 21 (Android 5.0)

## Milestones & Tasks

### Milestone 1: Project Foundation
**Goal**: Set up the project with all necessary dependencies and structure

- [x] Task 1: Add ML Kit dependencies to build.gradle
  - Add ML Kit Text Recognition
  - Add CameraX dependencies
  - Configure minSdk and targetSdk appropriately

- [x] Task 2: Add camera permissions to AndroidManifest.xml
  - CAMERA permission
  - Handle runtime permissions

- [x] Task 3: Create basic package structure
  ```
  com.example.videopokeradviser/
  ├── ui/
  │   ├── camera/
  │   ├── results/
  │   └── settings/
  ├── camera/
  ├── recognition/
  ├── strategy/
  ├── model/
  └── utils/
  ```

- [x] Task 4: Create app launcher icons
  - Create ic_launcher.png for all density folders (hdpi, mdpi, xhdpi, xxhdpi, xxxhdpi)
  - Create ic_launcher_round.png for all density folders
  - Update AndroidManifest.xml to reference the icons
  - Use poker/card-themed design for the app icon

### Milestone 2: Camera Integration
**Goal**: Implement camera functionality for capturing video poker screens

- [x] Task 4: Implement CameraX setup with preview
  - Create CameraFragment
  - Set up camera provider
  - Implement preview use case

- [x] Task 5: Add image capture functionality
  - Implement capture button
  - Set up ImageCapture use case
  - Handle captured image

- [x] Task 6: Implement automatic card detection from captured images (MVP approach)
  - Use Android-native grid-based detection for initial implementation
  - Divide image into 5 card regions with proper aspect ratios
  - Sort detected cards left-to-right for proper order
  - Extract individual card regions for ML Kit processing
  - Note: Sufficient for MVP, will upgrade to OpenCV for production accuracy

### Milestone 3: Card Recognition Core
**Goal**: Build the ML Kit integration to recognize cards from images

- [x] Task 7: Implement ML Kit Text Recognition setup
  - Initialize text recognizer
  - Configure recognition options
  - Handle recognition callbacks

- [ ] Task 8: Create Card data class
  ```kotlin
  data class Card(
      val rank: Rank,  // A, K, Q, J, 10-2
      val suit: Suit   // Hearts, Diamonds, Clubs, Spades
  )
  ```

- [ ] Task 9: Build text-to-card parser
  - Parse ranks: A, K, Q, J, 10, 9, 8, 7, 6, 5, 4, 3, 2
  - Parse suits: ♠, ♥, ♦, ♣ (or text equivalents)
  - Handle variations in text representation

- [ ] Task 10: Add image preprocessing
  - Crop to card regions
  - Enhance contrast
  - Convert to grayscale if needed

- [ ] Task 11: Integrate card detection with ML Kit recognition
  - Process detected card regions with ML Kit text recognizer
  - Map recognized text to corresponding card positions
  - Handle recognition errors and partial matches

### Milestone 4: Strategy Engine
**Goal**: Implement video poker logic and optimal strategy calculations

- [ ] Task 12: Create PokerHand evaluator
  - Implement hand rankings (Royal Flush to High Card)
  - Create hand comparison logic
  - Support 5-card evaluation

- [ ] Task 13: Implement Jacks or Better optimal strategy tables
  - Define payout table
  - Implement strategy rules
  - Create decision matrix for all 32 hold combinations

- [ ] Task 14: Build hold/discard recommendation engine
  - Calculate expected value for each hold combination
  - Determine optimal holds
  - Return hold/discard decisions

- [ ] Task 15: Add expected value calculator
  - Calculate EV for each possible play
  - Show potential payouts
  - Display optimal play EV

### Milestone 5: User Interface
**Goal**: Create intuitive UI for camera capture and results display

- [ ] Task 16: Create main camera screen
  - Camera preview with guides
  - Capture button
  - Flash toggle
  - Gallery access

- [ ] Task 17: Build results display
  - Show recognized cards
  - Overlay hold/discard indicators
  - Display strategy recommendation
  - Show expected value

- [ ] Task 18: Add game variant selection
  - Jacks or Better (default)
  - Deuces Wild
  - Double Bonus
  - Settings to add more variants

- [ ] Task 19: Create settings screen
  - Recognition sensitivity adjustments
  - Default game variant
  - Tutorial/help section

### Milestone 6: Testing & Validation
**Goal**: Ensure accuracy and reliability

- [ ] Task 20: Create test images dataset
  - Collect video poker screenshots
  - Various lighting conditions
  - Different video poker machines
  - Create test fixtures

- [ ] Task 21: Build unit tests for card recognition
  - Test parser accuracy
  - Test edge cases
  - Validate suit/rank detection

- [ ] Task 22: Add unit tests for strategy engine
  - Test hand evaluation
  - Validate strategy recommendations
  - Verify EV calculations

### Milestone 7: Enhancements
**Goal**: Improve accuracy and expand functionality

- [ ] Task 23: Add template matching fallback
  - Create card templates
  - Implement OpenCV template matching
  - Use as fallback when OCR fails

- [ ] Task 24: Implement suit symbol detection
  - Train custom model for suit symbols
  - Improve suit recognition accuracy
  - Handle stylized suit designs

- [ ] Task 25: Add support for multiple variants
  - Implement additional strategy tables
  - Add variant-specific rules
  - Expand UI for variant selection

### Milestone 8: Production-Grade Card Detection
**Goal**: Upgrade to OpenCV for robust card detection in real casino environments

**Prerequisites**: Complete end-to-end functionality (Milestones 1-7) and user testing

- [ ] Task 26: Integrate OpenCV Android SDK
  - Download and configure OpenCV 4.x for Android
  - Update build configuration for OpenCV module
  - Initialize OpenCV in application startup

- [ ] Task 27: Implement advanced edge detection
  - Replace grid-based detection with Canny edge detection
  - Add Gaussian blur and adaptive thresholding for varying lighting
  - Implement contour detection to find rectangular card shapes

- [ ] Task 28: Add perspective correction
  - Detect card corners using corner detection algorithms
  - Apply perspective transformation for angled photos
  - Handle rotation and skewed card orientations

- [ ] Task 29: Robust card filtering and validation
  - Enhanced aspect ratio validation using card geometry
  - Size-based filtering relative to image dimensions
  - Confidence scoring for detected card regions

- [ ] Task 30: Fallback detection strategies
  - Template matching for difficult lighting conditions
  - Multi-scale detection for varying card sizes
  - Combine multiple detection methods for reliability

**Success Criteria for OpenCV Upgrade:**
- 95%+ accuracy in varying casino lighting conditions
- Handles tilted/rotated cards up to 30 degrees
- Works with different video poker machine layouts
- Robust performance with phone shake and angle variations

## Implementation Guidelines

### For AI Agents (Claude Code)
1. **Sequential Execution**: Complete tasks in order within each milestone
2. **Testing**: Test each component before moving to the next
3. **Documentation**: Add KDoc comments for public APIs
4. **Code Style**: Follow Kotlin coding conventions
5. **Error Handling**: Implement proper error handling for camera and recognition failures
6. **OpenCV Strategy**: Complete Milestones 1-7 with current Android-native card detection first, then upgrade to OpenCV in Milestone 8 for production accuracy

### Key Technical Decisions
1. **ML Kit over Cloud APIs**: Free, offline, and sufficient for text recognition
2. **CameraX over Camera2**: Simpler API, better device compatibility
3. **MVVM Architecture**: Clean separation of concerns, testable
4. **Strategy Tables**: Hardcoded for performance (well-documented optimal plays)

### Success Criteria
- [ ] Accurately recognizes standard video poker cards
- [ ] Provides correct strategy recommendations for Jacks or Better
- [ ] Works reliably in typical casino lighting
- [ ] Responds quickly (< 2 seconds from capture to recommendation)
- [ ] Intuitive UI requiring minimal user instruction

## Next Steps
1. Start with Task 1: Add ML Kit dependencies
2. Work through high-priority tasks first
3. Test with static images before live camera
4. Iterate on recognition accuracy
5. Expand to additional game variants

## Resources
- [ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition)
- [CameraX Documentation](https://developer.android.com/training/camerax)
- [Video Poker Optimal Strategy](https://wizardofodds.com/games/video-poker/strategy/)
# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Status

This is a Video Poker Strategy Advisor Android application in early development. **Milestone 1 is complete** - project foundation, dependencies, structure, and launcher icons are implemented. Currently working on Milestone 2 (Camera Integration).

## Project Overview

An Android app that uses image recognition to analyze video poker hands from photos and provides optimal play recommendations. Users photograph their video poker screen, and the app identifies cards and suggests which to hold for maximum expected value.

## Key Architecture Decisions

- **ML Kit Text Recognition**: Use Google's on-device ML Kit (free, no API costs) for card recognition
- **CameraX**: For camera integration (simpler than Camera2 API)
- **MVVM Architecture**: With Repository pattern for clean separation of concerns
- **Strategy Tables**: Hardcode optimal play strategies (well-documented, no need for dynamic calculation)

## Development Commands

The Android project has been created with all foundation files and launcher icons. To work with it:

```bash
# Import into Android Studio: File > Open > Select project directory
# The project will automatically sync and download dependencies
```

**JAVA_HOME is configured** - Java 17 from Homebrew is set up permanently in ~/.zshrc, but bash tool sessions need explicit export

Common commands (prefix with JAVA_HOME export):

```bash
# Build the project
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew build

# Run tests
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew test

# Install on connected device
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew installDebug

# Clean build
export JAVA_HOME=/opt/homebrew/opt/openjdk@17 && ./gradlew clean
```

## Implementation Approach

Follow the tasks in VIDEO_POKER_IMPLEMENTATION_PLAN.md sequentially. The 25 tasks are organized into 7 milestones:

1. **Start with Milestone 1**: Project setup, dependencies, and structure
2. **Test incrementally**: Each component should be tested before moving forward
3. **Use static images first**: Test recognition accuracy before implementing live camera
4. **Focus on Jacks or Better**: Implement this variant fully before adding others

## Package Structure

Create this structure when setting up the project:

```
com.example.videopokeradviser/
├── ui/           # ViewModels, Fragments, Activities
├── camera/       # CameraX integration
├── recognition/  # ML Kit text recognition and card parsing
├── strategy/     # Poker hand evaluation and optimal play logic
├── model/        # Data classes (Card, Hand, etc.)
└── utils/        # Helper functions
```

## Critical Implementation Notes

1. **ML Kit Setup**: Add to app-level build.gradle:
   ```kotlin
   dependencies {
       implementation 'com.google.mlkit:text-recognition:16.0.0'
   }
   ```

2. **Card Recognition**: The parser must handle:
   - Ranks: A, K, Q, J, 10, 9, 8, 7, 6, 5, 4, 3, 2
   - Suits: ♠, ♥, ♦, ♣ (and text variants like "Hearts")

3. **Camera Permissions**: Required in AndroidManifest.xml:
   ```xml
   <uses-permission android:name="android.permission.CAMERA" />
   ```

4. **Strategy Implementation**: Start with Jacks or Better using documented optimal play tables from sources like Wizard of Odds

## Testing Approach

- Create a test dataset of video poker screenshots early
- Test card recognition with static images before camera integration
- Unit test the strategy engine independently of UI
- Verify expected value calculations against known optimal plays

## Development Best Practices

- Always build the project after making any changes
- Always check off the finished tasks in the VIDEO_POKER_IMPLEMENTATION_PLAN.md

## Deployment Notes

- I will handle installing the debug APK, once it builds hand it back over to me

## Completed Tasks

### Milestone 1: Project Foundation ✅ COMPLETE
- [x] Task 1: ML Kit dependencies added to build.gradle
- [x] Task 2: Camera permissions added to AndroidManifest.xml  
- [x] Task 3: Package structure created
- [x] Task 4: Launcher icons created (poker-themed Ace of Spades design)

### Milestone 2: Camera Integration ✅ COMPLETE
- [x] Task 4: CameraX setup with preview implemented
  - CameraFragment created with camera provider setup
  - Preview use case bound to PreviewView
  - Runtime permission handling implemented
  - MainActivity integration complete
- [x] Task 5: Image capture functionality added
  - ImageCapture use case implemented in CameraFragment
  - Capture button functionality working
  - Images saved to external media directory with timestamp
  - Error handling and user feedback via Toast messages
- [x] Task 6: Automatic card detection implemented
  - CardDetector class created with simple grid-based approach
  - Detects 5 card regions from captured images
  - Integrates with CameraFragment for automatic processing
  - Provides foundation for ML Kit text recognition

### Milestone 3: Card Recognition Core 🚧 IN PROGRESS
- [x] Task 7: ML Kit Text Recognition setup implemented
  - TextRecognizer class created with ML Kit integration
  - Supports single and multiple card text recognition
  - Proper callback handling for async recognition results
  - Integrated with CameraFragment for automatic text processing
  - Resource cleanup implemented in fragment lifecycle
- [x] Task 8: Card data class created
  - Card data class with rank and suit properties
  - Rank enum with values 2-A and parsing utilities
  - Suit enum with symbols (♠, ♥, ♦, ♣) and display names
  - String parsing utilities for card creation from text
- [x] Task 9: Text-to-card parser implemented
  - CardParser class handles multiple text formats (standard, separated, word-based)
  - Robust parsing of ranks (A, K, Q, J, 10-2) including text variants
  - Flexible suit parsing for symbols (♠, ♥, ♦, ♣) and text (Hearts, Spades, etc.)
  - Confidence scoring and best match selection for multiple recognition results
- [x] Task 10: Image preprocessing implemented
  - ImagePreprocessor class with contrast enhancement and grayscale conversion
  - Three processing levels: Light, Medium, Aggressive for different lighting conditions
  - Auto-detection of optimal processing level based on image brightness
  - Integrated with CardDetector to preprocess individual card regions
  - Sharpening and noise reduction capabilities for improved text recognition
- [x] Task 11: Card detection and ML Kit integration completed
  - CardRecognitionService orchestrates full recognition pipeline
  - Integrates CardDetector, ImagePreprocessor, TextRecognizer, and CardParser
  - Handles success, partial success, and failure scenarios with detailed feedback
  - Recognition statistics and confidence scoring for quality assessment
  - CameraFragment updated to use integrated service with comprehensive error handling

**Current Status**: Milestone 5 (User Interface) 🚧 IN PROGRESS - Task 16 complete.

### Milestone 4: Strategy Engine ✅ COMPLETE
- [x] Task 12: PokerHand evaluator created
  - HandRanking enum with rankings from High Card to Royal Flush
  - PokerHand data class with comparison logic and tiebreakers
  - PokerHandEvaluator with comprehensive hand evaluation logic
  - Supports all standard poker hand types including special cases (wheel straight)
  - Proper tiebreaker handling for hand comparison
- [x] Task 13: Jacks or Better strategy tables implemented
  - PayoutTable with configurable payouts and common presets (9/6, 8/5, 7/5, 6/5)
  - HoldCombination system for all 32 possible hold patterns
  - JacksOrBetterStrategy with heuristic expected value calculations
  - StrategyEngine with async support and caching for performance
  - Support for both preset and custom payout tables
- [x] Task 14: Hold/discard recommendation engine implemented
  - RecommendationEngine with accurate expected value calculations based on poker probabilities
  - HoldDiscardDecision class for clear hold/discard instructions with reasoning
  - Enhanced StrategyRecommendation with detailed decision explanations
  - Probability-based EV calculations for pairs, flushes, straights, and all hand types
  - Intelligent reasoning generation for user education
- [x] Task 15: Expected value calculator with detailed analytics implemented
  - ExpectedValueCalculator with precise probability-based EV breakdowns for each hand type
  - EVAnalyzer for comprehensive hand analysis with current vs optimal play comparison
  - Detailed EV reports showing probability distributions and payout contributions
  - StrategyEngine enhanced with async EV analysis and reporting capabilities
  - Support for EV comparison across all 32 possible hold combinations

### Milestone 5: User Interface 🚧 IN PROGRESS
- [x] Task 16: Main camera screen implemented
  - Enhanced camera preview with professional camera app layout
  - Flash toggle functionality with torch control and visual feedback
  - Gallery access for processing existing video poker photos
  - Flexible design supporting different video poker machine layouts
  - Instructions overlay with dismiss functionality for better UX
  - Integrated card recognition for both captured and gallery images
- [x] Task 17: Results display implemented
  - ResultsFragment shows recognized cards with visual hold/discard indicators
  - CardDisplayView custom component with card-specific hold/discard states
  - Strategy recommendation display with optimal play instructions and reasoning
  - Current hand evaluation and payout information
  - Alternative strategies with EV comparison (collapsible section)
  - Expected value display and detailed strategy explanations
  - Navigation integration with CameraFragment for seamless card analysis workflow

**Previous Status**: Milestone 3 (Card Recognition Core) ✅ COMPLETE.

**Implementation Notes**: 
- Task 6 uses Android-native image processing with simple grid-based card detection
- Strategic approach: MVP first, then OpenCV upgrade for production accuracy
- Current approach sufficient for end-to-end testing and user feedback
- OpenCV upgrade planned for Milestone 8 after core functionality is complete

## Claude Code Memories

- Keep CLAUDE.md updated with any major changes or things that claude code needs to know
- Launcher icons: Poker-themed design with Ace of Spades on green felt background
- Icons generated for all densities (mdpi through xxxhdpi) with both regular and round variants
- Project builds successfully with the JAVA_HOME export prefix
- CameraFragment: Uses CameraX with runtime permissions, preview working correctly
- MainActivity loads CameraFragment in fragment container
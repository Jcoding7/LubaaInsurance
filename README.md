# Lubaa Insurance Android App

A modern Android application for insurance services with Google Maps integration, location tracking, and navigation functionality.

## 🚀 Features

- **Google Maps Integration**: Interactive maps with location services
- **Navigation System**: Real-time navigation with map rotation
- **Location Tracking**: High-frequency location updates for precise tracking
- **Modern UI**: Material Design components with responsive layout
- **Security**: Proper permission handling and security best practices
- **Multi-language Support**: Fully localized English interface

## 📱 Screenshots

The app includes comprehensive visual documentation with screenshots from both emulator and live device testing.

## 🛠️ Technical Stack

- **Language**: Kotlin
- **Platform**: Android (API 24+)
- **Architecture**: MVVM with Android Architecture Components
- **Maps**: Google Maps SDK for Android
- **Location**: Google Play Services Location API
- **Testing**: JUnit, Espresso, AndroidX Test
- **Build System**: Gradle with Kotlin DSL

## 🏗️ Project Structure

```
app/
├── src/
│   ├── main/
│   │   ├── java/com/example/lubaainsurance/
│   │   │   ├── MainActivity.kt
│   │   │   ├── MapRotationManager.kt
│   │   │   └── NavigationSystem.kt
│   │   ├── res/
│   │   │   ├── layout/
│   │   │   ├── values/
│   │   │   └── xml/
│   │   └── AndroidManifest.xml
│   ├── androidTest/
│   └── test/
├── build.gradle.kts
└── proguard-rules.pro
```

## 🚀 Getting Started

### Prerequisites

- Android Studio Arctic Fox or later
- Android SDK API 24 or higher
- Google Maps API Key
- Android device or emulator for testing

### Setup Instructions

1. **Clone the repository**
   ```bash
   git clone <repository-url>
   cd LubaaInsurance
   ```

2. **Configure Google Maps API Key**
   - Create a `map.xml` file in the project root
   - Add your Google Maps API key to the file
   - The file is automatically excluded from version control

3. **Build the project**
   ```bash
   ./gradlew build
   ```

4. **Run tests**
   ```bash
   ./gradlew test
   ./gradlew connectedAndroidTest
   ```

5. **Install on device**
   ```bash
   ./gradlew installDebug
   ```

## 🧪 Testing

The project includes comprehensive testing:

- **Unit Tests**: Core functionality and business logic
- **Instrumented Tests**: UI components and integration testing
- **Lint Analysis**: Code quality and security checks

### Running Tests

```bash
# Unit tests
./gradlew test

# Instrumented tests (requires connected device)
./gradlew connectedAndroidTest

# Lint analysis
./gradlew lint

# Complete build with all checks
./gradlew build
```

## 🔒 Security Features

- Explicit permission checks for location services
- Proper error handling for location requests
- Security-focused lint analysis
- No hardcoded secrets or API keys in source code

## 📚 Documentation

Comprehensive documentation is available in the `docs/` directory:

- **API Integration**: Google Maps and location services setup
- **Performance Metrics**: App performance analysis and optimization
- **User Guide**: End-user documentation
- **Crash Analysis**: Debugging and troubleshooting guide
- **Traffic Toggle Changes**: Feature implementation details
- **Chinese Text Replacement Report**: Localization process documentation

## 🔧 Development

### Code Quality

The project maintains high code quality standards:

- Kotlin coding conventions
- Proper error handling
- Comprehensive test coverage
- Security best practices
- Performance optimization

### Build Configuration

- **Minimum SDK**: API 24 (Android 7.0)
- **Target SDK**: API 36 (Android 16)
- **Compile SDK**: API 36
- **Java Version**: 11
- **Kotlin JVM Target**: 11

## 🚀 Deployment

The app is ready for deployment with:

- Optimized build configuration
- Proper ProGuard rules
- Security-compliant code
- Comprehensive testing coverage

## 📄 License

This project is developed for Lubaa Insurance services.

## 🤝 Contributing

1. Follow Kotlin coding conventions
2. Write comprehensive tests for new features
3. Ensure all lint checks pass
4. Update documentation for significant changes
5. Test on both emulator and physical devices

## 📞 Support

For technical support or questions about the application, please refer to the documentation in the `docs/` directory or contact the development team.

---

**Version**: 1.0  
**Last Updated**: Project completion with full English localization  
**Status**: Production Ready ✅
# List available recipes
default:
    @just --list

# Build the distributable JetBrains plugin archive
build:
    ./gradlew buildPlugin

# Run the unit and IntelliJ Platform integration test suite
test:
    ./gradlew test

# Verify plugin compatibility against recommended JetBrains IDE builds
verify:
    ./gradlew verifyPlugin

# Launch a sandboxed IntelliJ IDEA instance with the plugin installed
run:
    ./gradlew runIde

# Full local verification pipeline: test, build, and verify
ci:
    ./gradlew check buildPlugin verifyPlugin

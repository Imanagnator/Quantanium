# Contributing to Quantanium

Thank you for helping improve **Quantanium**!

## Workflow

1. **Create a branch** from `main` using a clear prefix:
   - `feat/<short-name>` for new features
   - `fix/<short-name>` for bug fixes
   - `docs/<short-name>` for documentation
2. **Keep changes focused**: avoid unrelated edits, hardcoded secrets, or dead-end UI elements.
3. **Update version & changelog** when preparing a release:
   - Bump `VERSION_CODE` and `VERSION_NAME` in `version.properties`.
   - Record user-facing changes in `CHANGELOG.md`.
4. **Verify checks**: ensure `./gradlew lintDebug` and `./gradlew testDebugUnitTest` pass before opening a pull request.

## Commit Style

Use clear, descriptive commit messages (Conventional Commits recommended):

- `feat: add custom adaptive icon and dark theme`
- `ci: build both debug and release APKs`
- `docs: add beginner keystore setup guide`

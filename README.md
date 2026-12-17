# ElytraFinder (Fabric 1.21.11)

This archive is laid out as a Gradle project. Extract it, then run `gradle build` with JDK 21 and internet access. The output mod JAR is in `build/libs/`.

## GitHub Actions

The workflow at `.github/workflows/build.yml` builds with JDK 21 and Gradle 9.9.3 on each push, and on manual dispatch. The compiled JAR is uploaded as the `elytrafinder-1.21.11-jar` artifact.

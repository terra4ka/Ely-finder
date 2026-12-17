# ElytraFinder (Fabric 1.21.11)

## Build locally

Requirements: JDK 21 and internet access.

```bash
gradle build
```

The mod JAR is written to `build/libs/`.

## Build with GitHub Actions

1. Upload the contents of this project folder to the root of your `Ely-finder` repository (not the outer folder itself).
2. Commit the upload to the `main` branch.
3. Open the repository's **Actions** tab and select **Build ElytraFinder JAR**.
4. Open the successful run and download the `elytrafinder-1.21.11-jar` artifact.
5. Extract the artifact ZIP. The `.jar` inside is the Fabric mod.

The workflow uses JDK 21 and Gradle 9.9.3, then uploads `build/libs/elytrafinder-*.jar` as a workflow artifact.

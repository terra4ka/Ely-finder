@echo off
setlocal
set "REPO=https://github.com/terra4ka/Ely-finder.git"
set "TARGET=%TEMP%\ElytraFinder-GitHub-Upload"

echo ==============================================
echo ElytraFinder - upload corrected project layout
echo ==============================================
where git >nul 2>nul
if errorlevel 1 (
  echo Git was not found. Install Git for Windows, then run this file again.
  echo https://git-scm.com/download/win
  pause
  exit /b 1
)

if exist "%TARGET%" rmdir /s /q "%TARGET%"
echo Cloning your repository...
git clone "%REPO%" "%TARGET%"
if errorlevel 1 goto failed

echo Copying correctly structured source files...
copy /y "%~dp0build.gradle" "%TARGET%\build.gradle" >nul
copy /y "%~dp0gradle.properties" "%TARGET%\gradle.properties" >nul
copy /y "%~dp0settings.gradle" "%TARGET%\settings.gradle" >nul
if exist "%~dp0src" xcopy "%~dp0src" "%TARGET%\src\" /E /I /Y >nul
if exist "%~dp0.github" xcopy "%~dp0.github" "%TARGET%\.github\" /E /I /Y >nul
copy /y "%~dp0README.md" "%TARGET%\README.md" >nul
copy /y "%~dp0.gitignore" "%TARGET%\.gitignore" >nul
git -C "%TARGET%" config user.name "terra4ka"
git -C "%TARGET%" config user.email "355709091+terra4ka@users.noreply.github.com"

rem Remove the accidentally flattened source files from the repository root.
for %%F in (BeamRenderer.java ElytraConfig.java ElytraFinderClient.java ElytraMenuScreen.java EndCityFinder.java WaypointHudRenderer.java fabric.mod.json build.yml download) do (
  if exist "%TARGET%\%%F" del /q "%TARGET%\%%F"
)

echo Staging corrected project...
git -C "%TARGET%" add -A
git -C "%TARGET%" commit -m "Fix ElytraFinder project layout and build workflow"
if errorlevel 1 (
  echo No changes to commit, or Git could not create the commit.
  goto failed
)
echo Pushing to GitHub. Git Credential Manager may open a browser for sign-in...
git -C "%TARGET%" push origin main
if errorlevel 1 goto failed

echo.
echo Upload complete. GitHub Actions should now start the build.
echo Open: https://github.com/terra4ka/Ely-finder/actions
pause
exit /b 0

:failed
echo.
echo Upload did not complete. Check the Git error above.
echo Your source files are still safe in this extracted folder.
pause
exit /b 1

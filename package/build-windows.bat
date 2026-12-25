@echo off
REM Builds an .msi on Windows.
REM
REM Requires JDK 25 (which ships jpackage), the Clojure CLI, Babashka, and the
REM WiX Toolset 3.x for .msi output. Change --type msi to --type exe below to
REM produce a plain installer without WiX.

setlocal enabledelayedexpansion
REM UTF-8, so the (c) symbol in the copyright notice survives the trip from
REM branding.edn through this console into the MSI metadata.
chcp 65001 >nul
cd /d "%~dp0.."

for /f "usebackq delims=" %%i in (`bb -e "(:name (read-string (slurp \"resources/branding.edn\")))"`) do set APP_NAME=%%~i
for /f "usebackq delims=" %%i in (`bb -e "(:version (read-string (slurp \"resources/branding.edn\")))"`) do set APP_VERSION=%%~i
for /f "usebackq delims=" %%i in (`bb -e "(:vendor (read-string (slurp \"resources/branding.edn\")))"`) do set VENDOR=%%~i
for /f "usebackq delims=" %%i in (`bb -e "(:copyright (read-string (slurp \"resources/branding.edn\")))"`) do set COPYRIGHT=%%~i
for /f "usebackq delims=" %%i in (`bb -e "(get-in (read-string (slurp \"resources/branding.edn\")) [:icons :windows])"`) do set ICON=%%~i

set DIST_DIR=dist
set STAGE_DIR=target\jpackage-input

echo ==^> Building uberjar
call clojure -T:build uber || exit /b 1

echo ==^> Staging
REM Not dist: finished installers are kept there, earlier versions among them,
REM and this script used to delete them all on every build. The folder is made
REM if it is missing and otherwise left as it is.
if exist "%STAGE_DIR%" rmdir /s /q "%STAGE_DIR%"
if not exist "%DIST_DIR%" mkdir "%DIST_DIR%"
mkdir "%STAGE_DIR%"
copy target\csv-cleaver-*.jar "%STAGE_DIR%\" >nul
copy LICENSE "%STAGE_DIR%\" >nul
copy NOTICE "%STAGE_DIR%\" >nul
copy THIRD-PARTY.md "%STAGE_DIR%\" >nul

for %%f in ("%STAGE_DIR%\*.jar") do set MAIN_JAR=%%~nxf

set ICON_OPT=
if exist "%ICON%" set ICON_OPT=--icon "%ICON%"

REM jlink includes only the modules something declares a dependency on, and
REM nothing declares one on locale data. Without jdk.localedata the bundled
REM runtime carries data for a single locale and java.text formats every
REM language as English - Spanish text with 470,128 in it, which is what
REM shipped. --add-modules replaces jpackage's own detection rather than adding
REM to it, so the set is named in full.
echo ==^> jpackage
jpackage ^
  --type msi ^
  --name "%APP_NAME%" ^
  --app-version "%APP_VERSION%" ^
  --vendor "%VENDOR%" ^
  --copyright "%COPYRIGHT%" ^
  --license-file LICENSE ^
  --input "%STAGE_DIR%" ^
  --main-jar "%MAIN_JAR%" ^
  --add-modules java.se,jdk.localedata,jdk.charsets,jdk.crypto.ec,jdk.unsupported,jdk.zipfs,jdk.management ^
  --main-class csv_cleaver.main ^
  --dest "%DIST_DIR%" ^
  --win-dir-chooser ^
  --win-menu ^
  --win-shortcut ^
  --java-options "--enable-native-access=ALL-UNNAMED" ^
  --java-options "-Dfile.encoding=UTF-8" ^
  %ICON_OPT% || exit /b 1

echo ==^> Done
dir "%DIST_DIR%"

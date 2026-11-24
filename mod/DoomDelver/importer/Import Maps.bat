@echo off
rem Doom Delver importer: adds Doom maps (from any WAD you own) to your "My Maps" mod.
rem It runs on Delver's own Java, so there is nothing to install.
rem Drop WAD files (or .zip / .pk3 files holding one) on this file to open the importer with them.
setlocal
set "HERE=%~dp0"
set "GAME="

rem This folder is <Delver>\mods\DoomDelver\importer, or the Steam Workshop copy:
rem <Steam>\steamapps\workshop\content\249630\<id>\importer, five folders below the steamapps
rem folder of whichever Steam library Delver is installed in.
for %%G in ("%HERE%..\..\.." "%HERE%..\..\..\..\..\common\Delver") do (
  if not defined GAME if exist "%%~fG\delver.jar" set "GAME=%%~fG"
)
rem Otherwise ask Steam where it lives.
if not defined GAME (
  for /f "tokens=2,*" %%A in ('reg query "HKCU\Software\Valve\Steam" /v SteamPath 2^>nul ^| find "SteamPath"') do (
    if exist "%%B\steamapps\common\Delver\delver.jar" set "GAME=%%B\steamapps\common\Delver"
  )
)
if not defined GAME if exist "C:\Program Files (x86)\Steam\steamapps\common\Delver\delver.jar" set "GAME=C:\Program Files (x86)\Steam\steamapps\common\Delver"
if not defined GAME (
  echo Couldn't find Delver. Copy this importer folder to ^<Delver^>\mods\DoomDelver\importer and run it from there.
  pause
  exit /b 1
)

set "JAVA=%GAME%\jre-x64-windows\bin\javaw.exe"
if not exist "%JAVA%" (
  echo Couldn't find Delver's Java in "%GAME%".
  pause
  exit /b 1
)
if not exist "%HERE%DoomDelverImporter.jar" (
  echo DoomDelverImporter.jar is missing from this folder.
  pause
  exit /b 1
)
start "" "%JAVA%" -cp "%HERE%DoomDelverImporter.jar;%GAME%\delver.jar" doomdelver.wad2delver.Importer "%GAME%" %*

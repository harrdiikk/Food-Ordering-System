@echo off
cd /d "%~dp0"
javac -cp "lib/*" FoodApp.java
if errorlevel 1 (
    echo.
    echo Compile failed. Make sure a JDK 11 or newer is installed ^(type: javac -version^).
    pause
    exit /b
)
java -cp ".;lib/*" FoodApp
pause

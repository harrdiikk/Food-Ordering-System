#!/bin/sh
cd "$(dirname "$0")"
javac -cp "lib/*" FoodApp.java && java -cp ".:lib/*" FoodApp

FOOD ORDERING SYSTEM  (Java + JDBC + MySQL + HTML + Bootstrap)

FILES
  FoodApp.java   all the Java code: web server + the 7 features using JDBC
  index.html     the web page (Bootstrap design, hand-drawn food background)
  schema.sql     creates the database, tables and sample restaurants/dishes
  run.bat        compiles and starts the project on Windows (run.sh on Mac/Linux)
  lib/           put the MySQL Connector/J jar here

SETUP (one time)
  1. Install a JDK, version 11 or newer. Check with:  javac -version
  2. Download the MySQL Connector/J jar and put it in the lib folder
     (see lib/PUT-MYSQL-CONNECTOR-JAR-HERE.txt).
  3. Open MySQL Workbench and connect to your local server.
     File > Open SQL Script > choose schema.sql > click the lightning icon.
     This creates the database "foodapp". Running it again resets all data.
  4. Open FoodApp.java and change DB_PASSWORD (and DB_USER if it is not root)
     to your MySQL login. They are near the top of the file.

RUN
  Double-click run.bat (Windows), or in a terminal:
      javac -cp "lib/*" FoodApp.java
      java -cp ".;lib/*" FoodApp          (on Mac/Linux use ":" instead of ";")
  When you see "Connected to MySQL", open http://localhost:8080 in your browser.
  Keep the black console window open while you use the site. Close it to stop.

SEE YOUR DATA IN WORKBENCH
  SELECT * FROM users;       registered users (passwords are stored as hashes)
  SELECT * FROM cart;        items currently in carts
  SELECT * FROM orders;      placed and cancelled orders
  SELECT * FROM order_items; the dishes inside each order

WHERE EACH FEATURE LIVES IN FoodApp.java
  User registration   registerUser, loginUser
  Restaurant / menu   listRestaurants
  Search food         searchMenu
  Add to cart         addToCart, setCartQuantity, viewCart
  Calculate bill      calculateBill  (5% GST + Rs 30 delivery, change at the top of the file)
  Place / cancel      placeOrder, cancelOrder
  Order history       orderHistory

TROUBLESHOOTING
  "Could not connect to MySQL"  wrong DB_PASSWORD, MySQL not running, or schema.sql not run.
  "No suitable driver"          the Connector/J jar is missing from the lib folder.
  "Address already in use"      something else uses port 8080; close it or change 8080 in FoodApp.java.

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Food Ordering System (Java + JDBC + MySQL + HTML + Bootstrap).
 *
 * How it works:
 *   1. This program starts a small web server on http://localhost:8080
 *   2. The browser loads index.html (the Bootstrap page).
 *   3. The page calls the "/api/..." addresses below, and each one runs JDBC code on MySQL.
 *
 * Run schema.sql in MySQL Workbench first, then change the three DB_ lines below.
 */
public class FoodApp {

    // ===== CHANGE THESE THREE LINES TO MATCH YOUR MYSQL =====
    static final String DB_URL = "jdbc:mysql://localhost:3306/foodapp?useSSL=false&allowPublicKeyRetrieval=true";
    static final String DB_USER = "root";
    static final String DB_PASSWORD = "your_mysql_password";

    // Bill settings
    static final double GST_RATE = 0.05;      // 5% tax
    static final double DELIVERY_FEE = 30.0;  // flat delivery charge in rupees

    // Logged-in users: login token -> user id (kept in memory, so a restart logs everyone out)
    static Map<String, Integer> sessions = new HashMap<>();

    // An error that is sent back to the browser with a status code (400, 401, 404 ...)
    static class ApiException extends Exception {
        int status;

        ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    // ================================================================
    // Start of the program
    // ================================================================
    public static void main(String[] args) throws Exception {
        try {
            Connection test = getConnection();
            test.close();
            System.out.println("Connected to MySQL.");
        } catch (SQLException e) {
            System.out.println("Could not connect to MySQL: " + e.getMessage());
            System.out.println("Check DB_USER and DB_PASSWORD in FoodApp.java, and that schema.sql was run.");
            return;
        }

        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.createContext("/api/", new ApiHandler());
        server.createContext("/", new PageHandler());
        server.start();
        System.out.println("Open http://localhost:8080 in your browser.");
    }

    static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(DB_URL, DB_USER, DB_PASSWORD);
    }

    // ================================================================
    // Web server part
    // ================================================================

    // Sends index.html to the browser
    static class PageHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            String html = new String(Files.readAllBytes(Paths.get("index.html")), StandardCharsets.UTF_8);
            sendResponse(exchange, 200, "text/html; charset=UTF-8", html);
        }
    }

    // Handles every "/api/..." request and always answers with JSON
    static class ApiHandler implements HttpHandler {
        public void handle(HttpExchange exchange) throws IOException {
            int status = 200;
            String result;
            try {
                Map<String, String> params = readParams(exchange);
                String path = exchange.getRequestURI().getPath();
                result = route(path, params, exchange);
            } catch (ApiException e) {
                status = e.status;
                result = "{\"error\":" + quote(e.getMessage()) + "}";
            } catch (Exception e) {
                e.printStackTrace();
                status = 500;
                result = "{\"error\":\"Server error. See the console for details.\"}";
            }
            sendResponse(exchange, status, "application/json; charset=UTF-8", result);
        }
    }

    // Decides which feature to run for each address
    static String route(String path, Map<String, String> p, HttpExchange exchange) throws Exception {
        // These work without logging in
        if (path.equals("/api/register")) return registerUser(p);
        if (path.equals("/api/login")) return loginUser(p);
        if (path.equals("/api/restaurants")) return listRestaurants();
        if (path.equals("/api/menu")) return searchMenu(p);

        // Everything below needs a logged-in user
        int userId = getLoggedInUser(exchange);
        if (path.equals("/api/cart")) return viewCart(userId);
        if (path.equals("/api/cart/add")) return addToCart(userId, p);
        if (path.equals("/api/cart/set")) return setCartQuantity(userId, p);
        if (path.equals("/api/order/place")) return placeOrder(userId);
        if (path.equals("/api/order/cancel")) return cancelOrder(userId, p);
        if (path.equals("/api/orders")) return orderHistory(userId);

        throw new ApiException(404, "Unknown address");
    }

    // ================================================================
    // Feature 1: User registration (and login)
    // ================================================================
    static String registerUser(Map<String, String> p) throws Exception {
        String name = required(p, "name");
        String email = required(p, "email").toLowerCase();
        String password = required(p, "password");
        if (password.length() < 6) {
            throw new ApiException(400, "Password must be at least 6 characters");
        }

        try (Connection con = getConnection()) {
            // Is the email already used?
            PreparedStatement check = con.prepareStatement("SELECT id FROM users WHERE email = ?");
            check.setString(1, email);
            ResultSet rs = check.executeQuery();
            if (rs.next()) {
                throw new ApiException(409, "This email is already registered");
            }

            // Save the new user (the password is stored as a hash, never as plain text)
            PreparedStatement insert = con.prepareStatement(
                    "INSERT INTO users (name, email, password_hash) VALUES (?, ?, ?)");
            insert.setString(1, name);
            insert.setString(2, email);
            insert.setString(3, hashPassword(password));
            insert.executeUpdate();
        }
        return "{\"message\":\"Registered\"}";
    }

    static String loginUser(Map<String, String> p) throws Exception {
        String email = required(p, "email").toLowerCase();
        String password = required(p, "password");

        try (Connection con = getConnection()) {
            PreparedStatement ps = con.prepareStatement(
                    "SELECT id, name FROM users WHERE email = ? AND password_hash = ?");
            ps.setString(1, email);
            ps.setString(2, hashPassword(password));
            ResultSet rs = ps.executeQuery();
            if (!rs.next()) {
                throw new ApiException(401, "Wrong email or password");
            }

            String token = UUID.randomUUID().toString();
            sessions.put(token, rs.getInt("id"));
            return "{\"token\":" + quote(token) + ",\"name\":" + quote(rs.getString("name")) + "}";
        }
    }

    // ================================================================
    // Feature 2: Restaurant / menu listing
    // ================================================================
    static String listRestaurants() throws Exception {
        try (Connection con = getConnection()) {
            PreparedStatement ps = con.prepareStatement(
                    "SELECT id, name, cuisine, address FROM restaurants ORDER BY name");
            ResultSet rs = ps.executeQuery();

            StringBuilder json = new StringBuilder("[");
            boolean first = true;
            while (rs.next()) {
                if (!first) json.append(",");
                first = false;
                json.append("{\"id\":").append(rs.getInt("id"));
                json.append(",\"name\":").append(quote(rs.getString("name")));
                json.append(",\"cuisine\":").append(quote(rs.getString("cuisine")));
                json.append(",\"address\":").append(quote(rs.getString("address")));
                json.append("}");
            }
            json.append("]");
            return json.toString();
        }
    }

    // ================================================================
    // Feature 3: Search food (also used to show one restaurant's menu)
    // ================================================================
    static String searchMenu(Map<String, String> p) throws Exception {
        String text = "";
        if (p.get("q") != null) {
            text = p.get("q").trim();
        }
        String like = "%" + text + "%";

        String sql = "SELECT m.id, m.name, m.category, m.price, r.name AS restaurant "
                + "FROM menu_items m JOIN restaurants r ON r.id = m.restaurant_id "
                + "WHERE (m.name LIKE ? OR m.category LIKE ? OR r.name LIKE ?)";

        // If a restaurant was chosen, show only its dishes
        boolean filterByRestaurant = p.get("restaurantId") != null && !p.get("restaurantId").isEmpty();
        if (filterByRestaurant) {
            sql = sql + " AND r.id = ?";
        }
        sql = sql + " ORDER BY r.name, m.name";

        try (Connection con = getConnection()) {
            PreparedStatement ps = con.prepareStatement(sql);
            ps.setString(1, like);
            ps.setString(2, like);
            ps.setString(3, like);
            if (filterByRestaurant) {
                ps.setInt(4, toInt(p, "restaurantId"));
            }
            ResultSet rs = ps.executeQuery();

            StringBuilder json = new StringBuilder("[");
            boolean first = true;
            while (rs.next()) {
                if (!first) json.append(",");
                first = false;
                json.append("{\"id\":").append(rs.getInt("id"));
                json.append(",\"name\":").append(quote(rs.getString("name")));
                json.append(",\"category\":").append(quote(rs.getString("category")));
                json.append(",\"price\":").append(money(rs.getDouble("price")));
                json.append(",\"restaurant\":").append(quote(rs.getString("restaurant")));
                json.append("}");
            }
            json.append("]");
            return json.toString();
        }
    }

    // ================================================================
    // Feature 4: Add to cart
    // ================================================================
    static String addToCart(int userId, Map<String, String> p) throws Exception {
        int itemId = toInt(p, "itemId");

        try (Connection con = getConnection()) {
            // Does this dish exist?
            PreparedStatement findDish = con.prepareStatement("SELECT id FROM menu_items WHERE id = ?");
            findDish.setInt(1, itemId);
            if (!findDish.executeQuery().next()) {
                throw new ApiException(404, "Dish not found");
            }

            // Is it already in this user's cart?
            PreparedStatement findCart = con.prepareStatement(
                    "SELECT quantity FROM cart WHERE user_id = ? AND item_id = ?");
            findCart.setInt(1, userId);
            findCart.setInt(2, itemId);

            if (findCart.executeQuery().next()) {
                // Yes: increase the quantity by 1
                PreparedStatement update = con.prepareStatement(
                        "UPDATE cart SET quantity = quantity + 1 WHERE user_id = ? AND item_id = ?");
                update.setInt(1, userId);
                update.setInt(2, itemId);
                update.executeUpdate();
            } else {
                // No: add a new cart row with quantity 1
                PreparedStatement insert = con.prepareStatement(
                        "INSERT INTO cart (user_id, item_id, quantity) VALUES (?, ?, 1)");
                insert.setInt(1, userId);
                insert.setInt(2, itemId);
                insert.executeUpdate();
            }
        }
        return "{\"message\":\"Added\"}";
    }

    // Change a quantity directly. Quantity 0 removes the dish from the cart.
    static String setCartQuantity(int userId, Map<String, String> p) throws Exception {
        int itemId = toInt(p, "itemId");
        int quantity = toInt(p, "qty");

        try (Connection con = getConnection()) {
            if (quantity <= 0) {
                PreparedStatement delete = con.prepareStatement(
                        "DELETE FROM cart WHERE user_id = ? AND item_id = ?");
                delete.setInt(1, userId);
                delete.setInt(2, itemId);
                delete.executeUpdate();
            } else {
                PreparedStatement update = con.prepareStatement(
                        "UPDATE cart SET quantity = ? WHERE user_id = ? AND item_id = ?");
                update.setInt(1, quantity);
                update.setInt(2, userId);
                update.setInt(3, itemId);
                update.executeUpdate();
            }
        }
        return "{\"message\":\"Updated\"}";
    }

    // Shows the cart together with the bill
    static String viewCart(int userId) throws Exception {
        try (Connection con = getConnection()) {
            PreparedStatement ps = con.prepareStatement(
                    "SELECT m.id, m.name, m.price, c.quantity FROM cart c "
                            + "JOIN menu_items m ON m.id = c.item_id WHERE c.user_id = ? ORDER BY m.name");
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();

            StringBuilder items = new StringBuilder("[");
            boolean first = true;
            double subtotal = 0;
            while (rs.next()) {
                double price = rs.getDouble("price");
                int quantity = rs.getInt("quantity");
                double lineTotal = price * quantity;
                subtotal = subtotal + lineTotal;

                if (!first) items.append(",");
                first = false;
                items.append("{\"id\":").append(rs.getInt("id"));
                items.append(",\"name\":").append(quote(rs.getString("name")));
                items.append(",\"price\":").append(money(price));
                items.append(",\"qty\":").append(quantity);
                items.append(",\"lineTotal\":").append(money(lineTotal));
                items.append("}");
            }
            items.append("]");

            double[] bill = calculateBill(subtotal);
            return "{\"items\":" + items
                    + ",\"subtotal\":" + money(bill[0])
                    + ",\"tax\":" + money(bill[1])
                    + ",\"delivery\":" + money(bill[2])
                    + ",\"total\":" + money(bill[3]) + "}";
        }
    }

    // ================================================================
    // Feature 5: Calculate bill
    // Returns {subtotal, GST, delivery fee, total}
    // ================================================================
    static double[] calculateBill(double subtotal) {
        double tax = round2(subtotal * GST_RATE);
        double delivery = 0;
        if (subtotal > 0) {
            delivery = DELIVERY_FEE;
        }
        double total = round2(subtotal + tax + delivery);
        return new double[]{round2(subtotal), tax, delivery, total};
    }

    // ================================================================
    // Feature 6: Place order
    // All the steps happen in one transaction: either everything is saved, or nothing is.
    // ================================================================
    static String placeOrder(int userId) throws Exception {
        try (Connection con = getConnection()) {
            con.setAutoCommit(false);   // start the transaction
            try {
                // Step 1: create the order (the total is filled in at step 3)
                PreparedStatement newOrder = con.prepareStatement(
                        "INSERT INTO orders (user_id, total, status) VALUES (?, 0, 'PLACED')",
                        Statement.RETURN_GENERATED_KEYS);
                newOrder.setInt(1, userId);
                newOrder.executeUpdate();
                ResultSet keys = newOrder.getGeneratedKeys();
                keys.next();
                int orderId = keys.getInt(1);

                // Step 2: copy every cart row into order_items
                PreparedStatement cart = con.prepareStatement(
                        "SELECT m.name, m.price, c.quantity FROM cart c "
                                + "JOIN menu_items m ON m.id = c.item_id WHERE c.user_id = ?");
                cart.setInt(1, userId);
                ResultSet rs = cart.executeQuery();

                double subtotal = 0;
                while (rs.next()) {
                    double price = rs.getDouble("price");
                    int quantity = rs.getInt("quantity");
                    subtotal = subtotal + price * quantity;

                    PreparedStatement line = con.prepareStatement(
                            "INSERT INTO order_items (order_id, item_name, price, quantity) VALUES (?, ?, ?, ?)");
                    line.setInt(1, orderId);
                    line.setString(2, rs.getString("name"));
                    line.setDouble(3, price);
                    line.setInt(4, quantity);
                    line.executeUpdate();
                }
                if (subtotal == 0) {
                    throw new ApiException(400, "Your cart is empty");
                }

                // Step 3: store the final bill amount in the order
                double total = calculateBill(subtotal)[3];
                PreparedStatement setTotal = con.prepareStatement("UPDATE orders SET total = ? WHERE id = ?");
                setTotal.setDouble(1, total);
                setTotal.setInt(2, orderId);
                setTotal.executeUpdate();

                // Step 4: empty the cart
                PreparedStatement clear = con.prepareStatement("DELETE FROM cart WHERE user_id = ?");
                clear.setInt(1, userId);
                clear.executeUpdate();

                con.commit();   // save everything
                return "{\"orderId\":" + orderId + ",\"total\":" + money(total) + "}";
            } catch (Exception e) {
                con.rollback(); // something failed: undo everything
                throw e;
            }
        }
    }

    // ================================================================
    // Feature 6 (continued): Cancel order. Only orders with status PLACED can be cancelled.
    // ================================================================
    static String cancelOrder(int userId, Map<String, String> p) throws Exception {
        int orderId = toInt(p, "orderId");

        try (Connection con = getConnection()) {
            PreparedStatement ps = con.prepareStatement(
                    "UPDATE orders SET status = 'CANCELLED' WHERE id = ? AND user_id = ? AND status = 'PLACED'");
            ps.setInt(1, orderId);
            ps.setInt(2, userId);
            int rowsChanged = ps.executeUpdate();
            if (rowsChanged == 0) {
                throw new ApiException(400, "Order not found or it can no longer be cancelled");
            }
        }
        return "{\"message\":\"Cancelled\"}";
    }

    // ================================================================
    // Feature 7: Order history (one row per dish; the page groups them by order)
    // ================================================================
    static String orderHistory(int userId) throws Exception {
        try (Connection con = getConnection()) {
            PreparedStatement ps = con.prepareStatement(
                    "SELECT o.id, o.status, o.total, DATE_FORMAT(o.created_at, '%Y-%m-%d %H:%i') AS placed_at, "
                            + "i.item_name, i.price, i.quantity "
                            + "FROM orders o JOIN order_items i ON i.order_id = o.id "
                            + "WHERE o.user_id = ? ORDER BY o.id DESC");
            ps.setInt(1, userId);
            ResultSet rs = ps.executeQuery();

            StringBuilder json = new StringBuilder("[");
            boolean first = true;
            while (rs.next()) {
                if (!first) json.append(",");
                first = false;
                json.append("{\"orderId\":").append(rs.getInt("id"));
                json.append(",\"status\":").append(quote(rs.getString("status")));
                json.append(",\"total\":").append(money(rs.getDouble("total")));
                json.append(",\"placedAt\":").append(quote(rs.getString("placed_at")));
                json.append(",\"item\":").append(quote(rs.getString("item_name")));
                json.append(",\"price\":").append(money(rs.getDouble("price")));
                json.append(",\"qty\":").append(rs.getInt("quantity"));
                json.append("}");
            }
            json.append("]");
            return json.toString();
        }
    }

    // ================================================================
    // Small helper methods
    // ================================================================

    // Finds which user is logged in, using the token sent by the browser
    static int getLoggedInUser(HttpExchange exchange) throws ApiException {
        String token = exchange.getRequestHeaders().getFirst("X-Token");
        if (token == null || !sessions.containsKey(token)) {
            throw new ApiException(401, "Please log in");
        }
        return sessions.get(token);
    }

    // Gets a text value from the request, or fails if it is missing
    static String required(Map<String, String> p, String key) throws ApiException {
        String value = p.get(key);
        if (value == null || value.trim().isEmpty()) {
            throw new ApiException(400, key + " is required");
        }
        return value.trim();
    }

    // Gets a whole number from the request
    static int toInt(Map<String, String> p, String key) throws ApiException {
        try {
            return Integer.parseInt(required(p, key));
        } catch (NumberFormatException e) {
            throw new ApiException(400, key + " must be a number");
        }
    }

    // Turns a password into a 64-character SHA-256 hash
    static String hashPassword(String password) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(password.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : bytes) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    // Reads values sent in the address (?q=pizza) and in the form body (email=..&password=..)
    static Map<String, String> readParams(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getRawQuery();
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String all = (query == null ? "" : query) + "&" + body;

        Map<String, String> params = new HashMap<>();
        for (String pair : all.split("&")) {
            if (pair.isEmpty()) continue;
            String[] parts = pair.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = "";
            if (parts.length > 1) {
                value = URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            }
            params.put(key, value);
        }
        return params;
    }

    // Puts text inside quotes for JSON and escapes special characters
    static String quote(String text) {
        if (text == null) return "null";
        text = text.replace("\\", "\\\\").replace("\"", "\\\"");
        text = text.replace("\n", " ").replace("\r", " ").replace("\t", " ");
        return "\"" + text + "\"";
    }

    // Rounds to 2 decimal places
    static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    // Writes a rupee amount with exactly 2 decimals, e.g. 249.00
    static String money(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    static void sendResponse(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, bytes.length);
        OutputStream out = exchange.getResponseBody();
        out.write(bytes);
        out.close();
    }
}

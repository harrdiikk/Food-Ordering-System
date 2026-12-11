-- Food Ordering System: database setup
-- Run this whole script once in MySQL Workbench (File > Open SQL Script, then click the lightning icon).
-- Running it again deletes all data and starts fresh.

CREATE DATABASE IF NOT EXISTS foodapp;
USE foodapp;

DROP TABLE IF EXISTS order_items;
DROP TABLE IF EXISTS orders;
DROP TABLE IF EXISTS cart;
DROP TABLE IF EXISTS menu_items;
DROP TABLE IF EXISTS restaurants;
DROP TABLE IF EXISTS users;

-- Feature 1: user registration
CREATE TABLE users (
    id            INT AUTO_INCREMENT PRIMARY KEY,
    name          VARCHAR(80)  NOT NULL,
    email         VARCHAR(120) NOT NULL UNIQUE,
    password_hash CHAR(64)     NOT NULL
);

-- Feature 2: restaurant and menu listing
CREATE TABLE restaurants (
    id      INT AUTO_INCREMENT PRIMARY KEY,
    name    VARCHAR(100) NOT NULL,
    cuisine VARCHAR(50),
    address VARCHAR(150)
);

CREATE TABLE menu_items (
    id            INT AUTO_INCREMENT PRIMARY KEY,
    restaurant_id INT NOT NULL,
    name          VARCHAR(100) NOT NULL,
    category      VARCHAR(50),
    price         DECIMAL(8,2) NOT NULL,
    FOREIGN KEY (restaurant_id) REFERENCES restaurants(id)
);

-- Feature 4: cart (one row per user per dish)
CREATE TABLE cart (
    user_id  INT NOT NULL,
    item_id  INT NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (user_id, item_id),
    FOREIGN KEY (user_id) REFERENCES users(id),
    FOREIGN KEY (item_id) REFERENCES menu_items(id)
);

-- Features 5 and 7: place/cancel order and order history
CREATE TABLE orders (
    id         INT AUTO_INCREMENT PRIMARY KEY,
    user_id    INT NOT NULL,
    total      DECIMAL(10,2) NOT NULL,
    status     VARCHAR(15) NOT NULL,            -- PLACED or CANCELLED
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (user_id) REFERENCES users(id)
);

-- The dish name and price are copied here, so old orders never change if the menu changes later
CREATE TABLE order_items (
    order_id  INT NOT NULL,
    item_name VARCHAR(100) NOT NULL,
    price     DECIMAL(8,2) NOT NULL,
    quantity  INT NOT NULL,
    FOREIGN KEY (order_id) REFERENCES orders(id)
);

-- Sample data
INSERT INTO restaurants (name, cuisine, address) VALUES
    ('Spice Garden', 'North Indian', 'MG Road'),
    ('Pizza Corner', 'Italian', 'Station Road'),
    ('Dragon Wok', 'Chinese', 'Lake View');

INSERT INTO menu_items (restaurant_id, name, category, price) VALUES
    (1, 'Butter Chicken',    'Main Course', 280),
    (1, 'Paneer Tikka',      'Starter',     220),
    (1, 'Garlic Naan',       'Bread',        50),
    (2, 'Margherita Pizza',  'Pizza',       249),
    (2, 'Pasta Alfredo',     'Pasta',       230),
    (2, 'Garlic Bread',      'Starter',     120),
    (3, 'Veg Hakka Noodles', 'Noodles',     180),
    (3, 'Manchurian Gravy',  'Main Course', 200),
    (3, 'Spring Rolls',      'Starter',     150);

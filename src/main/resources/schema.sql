CREATE TABLE IF NOT EXISTS accounts (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  email VARCHAR(254) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(20) NOT NULL
);
CREATE TABLE IF NOT EXISTS account_profiles (
  account_id BIGINT PRIMARY KEY,
  first_name VARCHAR(80) NOT NULL,
  last_name VARCHAR(80) NOT NULL,
  mobile_number VARCHAR(16) NOT NULL,
  gender VARCHAR(20) NOT NULL,
  FOREIGN KEY (account_id) REFERENCES accounts(id)
);
CREATE TABLE IF NOT EXISTS email_challenges (
  email VARCHAR(254) PRIMARY KEY,
  owner_token VARCHAR(36),
  code_hash VARCHAR(100),
  last_sent TIMESTAMP(6) NULL,
  send_count INT NOT NULL DEFAULT 0,
  failed_attempts INT NOT NULL DEFAULT 0,
  verified BOOLEAN NOT NULL DEFAULT FALSE
);
CREATE TABLE IF NOT EXISTS password_reset_challenges LIKE email_challenges;
CREATE TABLE IF NOT EXISTS hotels (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  owner_id BIGINT NOT NULL,
  name VARCHAR(150) NOT NULL,
  city VARCHAR(100) NOT NULL,
  address VARCHAR(255) NOT NULL,
  description VARCHAR(2000) NOT NULL,
  photo_url VARCHAR(1000),
  FOREIGN KEY (owner_id) REFERENCES accounts(id)
);
CREATE TABLE IF NOT EXISTS rooms (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  hotel_id BIGINT NOT NULL,
  name VARCHAR(150) NOT NULL,
  capacity INT NOT NULL,
  nightly_rate DECIMAL(10,2) NOT NULL,
  FOREIGN KEY (hotel_id) REFERENCES hotels(id)
);
CREATE TABLE IF NOT EXISTS bookings (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  room_id BIGINT NOT NULL,
  guest_id BIGINT NOT NULL,
  guests INT NOT NULL,
  check_in DATE NOT NULL,
  check_out DATE NOT NULL,
  total DECIMAL(14,2) NOT NULL,
  cancelled BOOLEAN NOT NULL DEFAULT FALSE,
  FOREIGN KEY (room_id) REFERENCES rooms(id),
  FOREIGN KEY (guest_id) REFERENCES accounts(id),
  INDEX booking_availability (room_id, cancelled, check_in, check_out)
);

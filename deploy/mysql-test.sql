-- Run once on a local MySQL 8.0.18+ server with a database administrator account.
-- Save the generated password from the CREATE USER result in CLOUDCHAT_TEST_DB_PASSWORD for the test session.
-- If the user already exists, keep its current password and skip CREATE USER.
CREATE DATABASE IF NOT EXISTS cloudchat_test
    CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_cs;

CREATE USER 'cloudchat_test'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES
    ON cloudchat_test.* TO 'cloudchat_test'@'localhost';

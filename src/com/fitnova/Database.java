package com.fitnova;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class Database {
    private Database() {}
    public static Connection connect() throws SQLException {
        String url = System.getenv().getOrDefault("FITNOVA_DB_URL", "jdbc:mysql://localhost:3306/fitnova_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC");
        String user = System.getenv().getOrDefault("FITNOVA_DB_USER", "root");
        String pass = System.getenv().getOrDefault("FITNOVA_DB_PASSWORD", "");
        return DriverManager.getConnection(url, user, pass);
    }
}

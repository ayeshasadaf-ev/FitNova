package com.fitnova;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

public final class Database {
    private Database() {}
    private static boolean logged = false;

    private static String env(String k) { String v = System.getenv(k); return v == null ? "" : v.trim(); }

    /** Uses FITNOVA_DB_* if set, otherwise Railway's MYSQL* variables, otherwise localhost. */
    public static Connection connect() throws SQLException {
        String url = env("FITNOVA_DB_URL"), user = env("FITNOVA_DB_USER"), pass = System.getenv("FITNOVA_DB_PASSWORD");
        String src = "FITNOVA_DB_URL";
        if (url.isEmpty() && !env("MYSQLHOST").isEmpty()) {
            String port = env("MYSQLPORT").isEmpty() ? "3306" : env("MYSQLPORT");
            String db = env("MYSQLDATABASE").isEmpty() ? "railway" : env("MYSQLDATABASE");
            url = "jdbc:mysql://" + env("MYSQLHOST") + ":" + port + "/" + db + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";
            if (user.isEmpty()) user = env("MYSQLUSER");
            if (pass == null || pass.isEmpty()) pass = env("MYSQLPASSWORD");
            src = "MYSQL* variables";
        }
        if (url.isEmpty()) { url = "jdbc:mysql://localhost:3306/fitnova_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"; src = "built-in localhost default (no database variables found)"; }
        if (user.isEmpty()) user = "root";
        if (pass == null) pass = "";
        if (!logged) { logged = true; System.out.println("Database target: " + url + " as user '" + user + "' (from " + src + ")"); }
        return DriverManager.getConnection(url, user, pass);
    }
}

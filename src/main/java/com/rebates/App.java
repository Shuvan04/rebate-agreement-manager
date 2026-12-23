package com.rebates;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;

@SpringBootApplication
public class App {
    public static void main(String[] args) {
        SpringApplication.run(App.class, args);
    }

    @Bean
    ApplicationRunner demoData(JdbcClient db, DataSource source) {
        return args -> {
            if (db.sql("SELECT COUNT(*) FROM customers").query(Integer.class).single() == 0) {
                new ResourceDatabasePopulator(new ClassPathResource("demo.sql")).execute(source);
            }
        };
    }
}

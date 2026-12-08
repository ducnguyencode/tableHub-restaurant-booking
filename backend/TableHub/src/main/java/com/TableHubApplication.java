package com;

import com.common.AppTime;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

@SpringBootApplication
public class TableHubApplication {

    public static void main(String[] args) {
        // business rules are evaluated in Vietnam time whatever the server's own zone is (E07)
        TimeZone.setDefault(TimeZone.getTimeZone(AppTime.ZONE));
        SpringApplication.run(TableHubApplication.class, args);
    }
}

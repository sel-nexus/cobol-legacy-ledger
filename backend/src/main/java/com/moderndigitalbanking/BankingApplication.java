package com.moderndigitalbanking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** Start the independent banking API and its migration lifecycle. */
@SpringBootApplication
public class BankingApplication {
    /** Start Spring; startup failures propagate rather than serving partial state. */
    public static void main(String[] args) {
        SpringApplication.run(BankingApplication.class, args);
    }
}

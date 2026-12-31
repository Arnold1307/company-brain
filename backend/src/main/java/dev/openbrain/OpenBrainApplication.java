package dev.openbrain;

import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;

/** Accounts come from the identity module; Boot's generated in-memory user (and its logged password) is off. */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class OpenBrainApplication {

    public static void main(String[] args) {
        if (isCommand(args)) {
            // One-off command (--create-admin=...): no web server, exit when done.
            ConfigurableApplicationContext context = new SpringApplicationBuilder(OpenBrainApplication.class)
                    .web(WebApplicationType.NONE)
                    .run(args);
            System.exit(SpringApplication.exit(context));
        }
        SpringApplication.run(OpenBrainApplication.class, args);
    }

    static boolean isCommand(String[] args) {
        return Arrays.stream(args).anyMatch(a -> a.startsWith("--create-admin"));
    }
}

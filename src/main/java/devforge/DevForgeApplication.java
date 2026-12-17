package devforge;

import devforge.config.DotEnv;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class DevForgeApplication {

    public static void main(String[] args) {
        DotEnv.load();
        SpringApplication.run(DevForgeApplication.class, args);
    }
}

package com.shoplite;

import com.shoplite.config.StartupEventLogger;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class ShopliteApplication {

	public static void main(String[] args) {
		SpringApplication app = new SpringApplication(ShopliteApplication.class);
		app.addListeners(new StartupEventLogger());
		app.run(args);
	}
}

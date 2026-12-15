package com.lantz.bible;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Bible: a verse of the day and a search by reference, words or meaning, over one Qdrant
 * collection.
 */
@SpringBootApplication
@EnableConfigurationProperties(BibleProperties.class)
@EnableScheduling
// Not a utility class: Spring instantiates (and CGLIB-proxies) it as a @Configuration, so it needs
// a non-private constructor. Same targeted suppression as the other apps in this workspace.
@SuppressWarnings("PMD.UseUtilityClass")
public class BibleApplication {

  public static void main(final String[] args) {
    SpringApplication.run(BibleApplication.class, args);
  }
}

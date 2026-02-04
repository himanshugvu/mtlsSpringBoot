package demo.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HelloController {

  @GetMapping("/public/ping")
  public String ping() {
    return "pong";
  }

  @GetMapping("/hello")
  public String hello() {
    return "hello (secured)";
  }
}

package demo.server;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    return http
      .csrf(csrf -> csrf.disable())
      .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

      .authorizeHttpRequests(auth -> auth
        .requestMatchers("/public/**").permitAll()
        .anyRequest().authenticated()
      )

      // mTLS authentication (valid, trusted client cert => authenticated)
      .x509(x509 -> x509
        .subjectPrincipalRegex("CN=(.*?)(?:,|$)")
        .userDetailsService(mtlsUserDetailsService())
      )

      // JWT authentication (valid Bearer token => authenticated)
      .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))

      .build();
  }

  @Bean
  UserDetailsService mtlsUserDetailsService() {
    return cn -> User.withUsername(cn)
      .password("{noop}")
      .authorities("MTLS")
      .build();
  }
}

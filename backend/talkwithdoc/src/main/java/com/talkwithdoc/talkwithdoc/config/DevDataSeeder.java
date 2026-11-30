package com.talkwithdoc.talkwithdoc.config;

import com.talkwithdoc.talkwithdoc.entity.User;
import com.talkwithdoc.talkwithdoc.repo.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DevDataSeeder implements CommandLineRunner {

    private final UserRepository userRepository;

    @Override
    public void run(String... args) {
        User user = userRepository.findByEmail("dev@talkwithdoc.local")
                .orElseGet(() -> userRepository.save(User.builder()
                        .username("dev")
                        .email("dev@talkwithdoc.local")
                        .password("not-a-real-password") // placeholder until auth exists
                        .build()));
        log.info("Dev user id (send as X-User-Id header): {}", user.getId());
    }
}
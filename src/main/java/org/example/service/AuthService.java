package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.entity.User;
import org.example.repository.UserRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final SystemConfigService systemConfigService;

    @Transactional
    public User login(String username, String password) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("账号不存在"));

        if (user.getLockTime() != null && user.getLockTime().isAfter(LocalDateTime.now())) {
            throw new RuntimeException("账号已锁定，请于 " + user.getLockTime().withNano(0) + " 后重试");
        }

        if (!passwordEncoder.matches(password, user.getPassword())) {
            int maxFail = Math.max(1, systemConfigService.getInt("login.max.fail.count", 5));
            int lockMinutes = Math.max(1, systemConfigService.getInt("login.lock.minutes", 10));

            int count = (user.getFailCount() == null ? 0 : user.getFailCount()) + 1;
            user.setFailCount(count);

            if (count >= maxFail) {
                user.setLockTime(LocalDateTime.now().plusMinutes(lockMinutes));
                user.setFailCount(0);
                userRepository.save(user);
                throw new RuntimeException("连续输错" + maxFail + "次，账号已锁定" + lockMinutes + "分钟");
            }
            userRepository.save(user);
            throw new RuntimeException("密码错误，还剩 " + (maxFail - count) + " 次机会");
        }

        user.setFailCount(0);
        user.setLockTime(null);
        return userRepository.save(user);
    }
}
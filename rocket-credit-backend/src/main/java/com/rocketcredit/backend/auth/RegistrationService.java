package com.rocketcredit.backend.auth;

import com.rocketcredit.backend.fixtures.StarterDataService;
import com.rocketcredit.backend.users.UserEntity;
import com.rocketcredit.backend.users.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Account + its synthetic starter dataset are created in one transaction. */
@Service
public class RegistrationService {
    private final UserService userService;
    private final StarterDataService starterData;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public RegistrationService(UserService userService, StarterDataService starterData, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc=jdbc;
        this.userService = userService;
        this.starterData = starterData;
    }

    /** Create the user and its starter data. */
    @Transactional
    public UserEntity register(String email, String password, String displayName) {
        UserEntity user = userService.register(email, password, displayName);
        starterData.createFor(user);
        jdbc.update("INSERT INTO wallet_accounts(user_id) VALUES(?) ON CONFLICT DO NOTHING",user.getId());
        return user;
    }
}

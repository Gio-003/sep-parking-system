package com.example.psp_backend.payment.support;

import com.example.psp_backend.common.util.TokenUtils;
import com.example.psp_backend.model.Client;
import com.example.psp_backend.model.Role;
import com.example.psp_backend.model.UserAccount;
import com.example.psp_backend.repository.UserAccountRepository;

/** Korisnici PSP dashboard-a i njihovi JWT-ovi, za testove endpointa pod /api/client i /api/admin. */
public final class DashboardUsers {

    private DashboardUsers() {
    }

    public static UserAccount save(UserAccountRepository users, String username, Role role, Client client) {
        return users.save(UserAccount.builder()
                .username(username)
                .passwordHash("{noop}nije-bitno")
                .role(role)
                .client(client)
                .build());
    }

    public static String bearer(TokenUtils tokens, UserAccount user) {
        return "Bearer " + tokens.generateToken(user.getUsername(), user.getRole().name());
    }
}

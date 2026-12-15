package com.example.panel.support;

import com.example.panel.security.PanelUserPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;

/** Bound identities for payload integration tests that deliberately omit servlet filters. */
public final class BoundPanelActorFixture {
    private BoundPanelActorFixture() {}

    public static PanelUserPrincipal principal(UserDetailsService identities, String username) {
        var current = identities.loadUserByUsername(username);
        if (!(current instanceof PanelUserPrincipal account) || account.getUserId() <= 0 || !account.isEnabled())
            throw new IllegalStateException("Fixture must contain a current numeric panel account");
        return account;
    }

    public static Authentication controllerActor(UserDetailsService identities, String username, String... authorities) {
        var current = principal(identities, username);
        var grants = AuthorityUtils.createAuthorityList(authorities.length == 0 ? new String[]{"PAGE_DIALOGS"} : authorities);
        var account = new PanelUserPrincipal(current.getUserId(), current.getUsername(), current.getPassword(),
            current.isEnabled(), grants, current.getSessionVersion());
        var actor = UsernamePasswordAuthenticationToken.authenticated(account, null, grants);
        // addFilters=false does not install the HTTP principal into method-security context.
        SecurityContextHolder.getContext().setAuthentication(actor);
        return actor;
    }
}

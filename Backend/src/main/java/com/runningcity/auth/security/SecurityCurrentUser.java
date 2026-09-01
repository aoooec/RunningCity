package com.runningcity.auth.security;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

@Component
public class SecurityCurrentUser implements CurrentUser {
    @Override
    public long requireUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new BaseException(CommonResponseCode.UNAUTHORIZED);
        }
        try {
            long userId = Long.parseLong(jwt.getSubject());
            if (userId <= 0) {
                throw new NumberFormatException("non-positive subject");
            }
            return userId;
        } catch (NumberFormatException invalidSubject) {
            throw new BaseException(CommonResponseCode.UNAUTHORIZED);
        }
    }
}

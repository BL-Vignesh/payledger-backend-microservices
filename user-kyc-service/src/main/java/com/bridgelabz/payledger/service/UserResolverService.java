package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.entity.AppUser;
import com.bridgelabz.payledger.exception.UserNotFoundException;
import com.bridgelabz.payledger.repository.AppUserRepository;
import com.bridgelabz.payledger.security.CurrentUser;
import com.bridgelabz.payledger.security.KeycloakRealm;
import com.bridgelabz.payledger.security.KeycloakSecurityProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;

@Service
public class UserResolverService {

    private final AppUserRepository appUserRepository;
    private final KeycloakSecurityProperties securityProperties;

    public UserResolverService(
            AppUserRepository appUserRepository,
            KeycloakSecurityProperties securityProperties) {
        this.appUserRepository = appUserRepository;
        this.securityProperties = securityProperties;
    }

    @Transactional(readOnly = true)
    public AppUser resolveAppUser(CurrentUser currentUser) {
        if (StringUtils.hasText(currentUser.subject())) {
            Optional<AppUser> bySub = appUserRepository.findByKeycloakUserId(currentUser.subject());
            if (bySub.isPresent()) {
                return bySub.get();
            }
        }
        String realmName = currentUser.realm() == KeycloakRealm.STAFF
                ? securityProperties.admin().staffRealm()
                : securityProperties.admin().customerRealm();
        if (StringUtils.hasText(currentUser.username())) {
            Optional<AppUser> byUsername = appUserRepository.findByUsernameIgnoreCaseAndRealmName(
                    currentUser.username(),
                    realmName
            );
            if (byUsername.isPresent()) {
                return byUsername.get();
            }
        }
        throw new UserNotFoundException("Authenticated PayLedger user not found in payledger.app_user");
    }
}

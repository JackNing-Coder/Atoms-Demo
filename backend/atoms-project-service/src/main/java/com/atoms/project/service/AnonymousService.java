package com.atoms.project.service;

import com.atoms.common.repo.AnonymousUserRepo;
import com.atoms.common.util.IdGen;
import org.springframework.stereotype.Service;

/**
 * 匿名身份签发与校验：有效 token 复用，缺失/无效签发新 32 字节 hex token 并落库。
 */
@Service
public class AnonymousService {

    private final AnonymousUserRepo anonymousUserRepo;

    public AnonymousService(AnonymousUserRepo anonymousUserRepo) {
        this.anonymousUserRepo = anonymousUserRepo;
    }

    public record SessionResult(String token, boolean reused) {
    }

    public SessionResult issue(String candidateToken) {
        if (candidateToken != null && !candidateToken.isBlank()) {
            String candidate = candidateToken.trim();
            if (candidate.length() == 64 && anonymousUserRepo.exists(candidate)) {
                anonymousUserRepo.touch(candidate);
                return new SessionResult(candidate, true);
            }
        }
        String token = IdGen.anonToken();
        anonymousUserRepo.insert(token);
        return new SessionResult(token, false);
    }

    public boolean validate(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        String candidate = token.trim();
        if (candidate.length() != 64) {
            return false;
        }
        if (!anonymousUserRepo.exists(candidate)) {
            return false;
        }
        anonymousUserRepo.touch(candidate);
        return true;
    }
}

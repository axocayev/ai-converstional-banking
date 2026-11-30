package com.minibank.foundation;

import java.util.UUID;

/** Resolves only subjects obtained from validated tokens, never public request fields. */
public interface CustomerIdentityResolver {
    UUID resolve(String subject);
}

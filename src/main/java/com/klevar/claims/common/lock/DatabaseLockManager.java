package com.klevar.claims.common.lock;

public interface DatabaseLockManager {
    boolean tryAcquireTransactionLock(String lockName);
}

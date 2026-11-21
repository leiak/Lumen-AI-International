package com.lumen.extension.outbox;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * 单元测试用的空事务管理器。
 *
 * <p>只需要「有事务边界」这个语义, 不需要真的开事务。没有外层事务时
 * {@code PROPAGATION_REQUIRES_NEW} 不会触发 suspend/doSuspend, 所以这个空实现够用。
 */
public class NoopTxManager extends AbstractPlatformTransactionManager {

    @Override
    protected Object doGetTransaction() {
        return new Object();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        // no-op
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        // no-op
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        // no-op
    }
}

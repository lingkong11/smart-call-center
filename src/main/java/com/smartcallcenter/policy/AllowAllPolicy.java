package com.smartcallcenter.policy;

import org.springframework.stereotype.Component;

@Component
public class AllowAllPolicy implements CallPolicy {

    @Override
    public Decision evaluate(String callee) {
        return Decision.allow();
    }
}

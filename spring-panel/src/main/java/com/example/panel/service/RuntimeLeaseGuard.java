package com.example.panel.service;

/** Cooperative cancellation at each workload/I/O boundary; never authorizes an operator action. */
public final class RuntimeLeaseGuard {
    private RuntimeLeaseGuard() {}
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();
    public static void check() {
        for (Scope scope=CURRENT.get(); scope!=null; scope=scope.parent) scope.check.run();
    }
    static Scope enter(Runnable check) {
        var scope=new Scope(CURRENT.get(),check);CURRENT.set(scope);return scope;
    }
    static final class Scope implements AutoCloseable {
        private final Scope parent;
        private final Runnable check;
        Scope(Scope parent,Runnable check){this.parent=parent;this.check=check;}
        public void close(){if(parent==null)CURRENT.remove();else CURRENT.set(parent);}
    }
    public static final class Lost extends IllegalStateException {
        Lost(){super("Background lease ownership was lost; processing stopped");}
    }
}

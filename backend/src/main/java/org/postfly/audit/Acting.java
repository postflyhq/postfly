package org.postfly.audit;

/**
 * What a request that is let in knows its caller by, such as a user who is signed in. The audit log
 * finds it as the principal of the request.
 */
public interface Acting {

    /** The caller, as the audit log names it. */
    Actor actor();
}

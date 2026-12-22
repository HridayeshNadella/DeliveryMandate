package com.deliverymandate.gateway;

import org.springframework.http.HttpMethod;

/** Who may call what. Pure function of method + path so the rules are trivially unit-testable. */
public final class SecurityPolicy {

    /** OWNER: the shop owner, or an admin. ADMIN: the platform admin only. */
    public enum Access { PUBLIC, AUTHENTICATED, OWNER, ADMIN }

    private SecurityPolicy() {
    }

    public static Access required(HttpMethod method, String path) {
        if (path.startsWith("/auth/")) {
            return Access.PUBLIC;                       // register + login
        }
        if (path.equals("/owner") || path.startsWith("/owner/")) {
            return Access.OWNER;                        // a shop's incoming orders
        }
        if (path.equals("/shops") || path.equals("/shops/mine")) {
            return Access.OWNER;                        // making and finding your own shop
        }
        if (path.startsWith("/shops/")) {
            return HttpMethod.GET.equals(method) ? Access.PUBLIC : Access.OWNER;  // a customer opens a shop by its link
        }
        if (path.equals("/stock-levels") && HttpMethod.GET.equals(method)) {
            return Access.PUBLIC;                       // customers see how many are left
        }
        if (path.equals("/admin") || path.startsWith("/admin/")) {
            return Access.ADMIN;
        }
        if (path.equals("/products") || path.startsWith("/products/")) {
            return HttpMethod.GET.equals(method) ? Access.PUBLIC : Access.OWNER;  // browse freely, only the shop writes
        }
        return Access.AUTHENTICATED;                    // /orders, /notifications, anything new defaults to protected
    }
}

package com.amanahfi.payments.acceptance.support;

import io.cucumber.java.ParameterType;

public class ParameterTypes {

    @ParameterType("\\d+(?:\\.\\d+)? (?:AED|TRY)")
    public MoneyAmount money(String raw) {
        return MoneyAmount.parse(raw);
    }

    @ParameterType("accepted|forbidden|rejected as a conflict|rejected|unauthenticated|declined")
    public AcceptanceOutcome outcome(String raw) {
        return AcceptanceOutcome.fromLabel(raw);
    }

    @ParameterType("consent|payment|transfer|loan|case|wallet|mandate|Sharia rule catalogue|main video")
    public String entity(String raw) {
        return raw;
    }

    @ParameterType("customer|shopper|driver")
    public String role(String raw) {
        return raw;
    }

    @ParameterType("opens|has opened")
    public String opens(String raw) {
        return raw;
    }

    @ParameterType("sends|has sent")
    public String sends(String raw) {
        return raw;
    }

    @ParameterType("freezes|has frozen")
    public String freezes(String raw) {
        return raw;
    }

    @ParameterType("mints|has minted")
    public String mints(String raw) {
        return raw;
    }

    @ParameterType("authorises|has authorised")
    public String authorises(String raw) {
        return raw;
    }

    @ParameterType("an|no")
    public String presence(String raw) {
        return raw;
    }

    @ParameterType("debited|credited")
    public String direction(String raw) {
        return raw;
    }
}

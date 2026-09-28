package com.enterprise.openfinance.consentauthorization.domain.model;

/**
 * Who is asking for a consent operation, as established by the authenticated access token.
 *
 * @param customerId                   the PSU the token was issued for, or {@code null}
 * @param participantId                the client (TPP participant or first-party channel) calling the API, or
 *                                     {@code null}
 * @param firstPartyChannel            whether the client is one of the bank's own consent channels
 * @param strongCustomerAuthentication whether the PSU authenticated with strong customer authentication
 */
public record ConsentRequester(
        String customerId,
        String participantId,
        boolean firstPartyChannel,
        boolean strongCustomerAuthentication
) {

    public ConsentRequester {
        customerId = blankToNull(customerId);
        participantId = blankToNull(participantId);
    }

    public boolean isCustomer(String candidate) {
        return customerId != null && customerId.equals(candidate);
    }

    public boolean isParticipant(String candidate) {
        return participantId != null && participantId.equals(candidate);
    }

    /**
     * Only the PSU, through a first-party channel, can list the consents it has given.
     */
    public boolean canListConsentsOf(String candidateCustomerId) {
        return firstPartyChannel && isCustomer(candidateCustomerId);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}

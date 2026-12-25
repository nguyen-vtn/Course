package com.coursebooking.enums;

/**
 * Chiều biến động số dư ví trên bảng sổ cái [wallet_transactions].
 */
public enum WalletDirection {
    CREDIT("Cộng tiền"),
    DEBIT("Trừ tiền");

    private final String label;

    WalletDirection(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}

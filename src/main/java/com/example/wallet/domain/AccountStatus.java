package com.example.wallet.domain;

/** ACTIVE can send and receive; FROZEN is blocked by an admin; CLOSED is final (balance was 0). */
public enum AccountStatus {
    ACTIVE,
    FROZEN,
    CLOSED
}

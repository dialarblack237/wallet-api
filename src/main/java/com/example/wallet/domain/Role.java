package com.example.wallet.domain;

/** USER owns wallets and moves their own money; ADMIN funds, freezes, reverses and audits. */
public enum Role {
    USER,
    ADMIN
}

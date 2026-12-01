# Released Group event payloads

These binary fixtures contain only the payload. Type and version are stored separately by SQLite. The fixtures were
encoded independently of the Kotlin event codecs with `protoc` (`libprotoc 35.1`, compiler artifact
`com.google.protobuf:protoc:4.35.1`) using the ADR 0003 field numbers and the textproto below. They are checked in as
historical inputs and must not be regenerated as part of the build or test runs. Writer output need not match these
bytes exactly.

## `group-established-v1.pb`

Type `group-established`, version `1`. The display name has two spaces at each end.

```textproto
display_name: "  Café crew ☕  "
settlement_currency: "EUR"
```

## `settlement-currency-changed-v1.pb`

Type `settlement-currency-changed`, version `1`.

```textproto
settlement_currency: "CHF"
```

For provenance, the flags were `--proto_path=<scratch> --encode=<message> released.proto`; the two messages were
`GroupEstablishedV1` and `SettlementCurrencyChangedV1` in this standalone manifest:

```proto
syntax = "proto3";

message GroupEstablishedV1 {
  optional string display_name = 1;
  optional string settlement_currency = 2;
}

message SettlementCurrencyChangedV1 {
  optional string settlement_currency = 1;
}
```

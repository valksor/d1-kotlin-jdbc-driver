# json-codec Specification

## Purpose

Defines the behavior of a minimal JSON parser/writer, specialized for D1's JSON structure, that reads
and writes Cloudflare D1 HTTP API response and request bodies without external libraries.

## Requirements

### Requirement: Parsing JSON values

The parser MUST accept RFC 8259 compliant JSON text and return the 6 kinds of JSON values
(object / array / string / number / true and false / null) as the corresponding
Kotlin values. Whitespace around values (space / tab / LF / CR)
MUST be ignored.

#### Scenario: Parsing an object shaped like a D1 response

- **WHEN** JSON text with nested objects, arrays, strings, numbers and booleans is given, such as `{"success":true,"errors":[],"result":[{"results":[{"id":1,"name":"Zoë"}]}]}`
- **THEN** a value preserving the nested structure is returned, and each leaf can be extracted as its corresponding type (number, string, boolean, null)

#### Scenario: Deeply nested input

- **WHEN** JSON text with arrays and objects nested 100 levels deep is given
- **THEN** parsing succeeds without crashing (stack overflow etc.)

### Requirement: Interpreting string escapes and Unicode

The parser MUST correctly interpret the escape sequences in JSON strings
(`\"` `\\` `\/` `\b` `\f` `\n` `\r` `\t` `\uXXXX`).
A `\uXXXX` surrogate pair MUST be restored as a single code point.

#### Scenario: Basic escapes

- **WHEN** `"a\"b\\c\nd"` is parsed
- **THEN** the string `a"b\c` + newline + `d` is returned

#### Scenario: Surrogate pair

- **WHEN** `"😀"` (the surrogate pair for the emoji 😀) is parsed
- **THEN** a string consisting of code point U+1F600 is returned

### Requirement: Interpreting numbers

The parser MUST interpret JSON numbers by these rules:
a number without a decimal point or exponent that fits in the Long range is returned as an integer without losing precision.
Anything else (fractions, exponent notation, outside the Long range) is returned as a Double.

#### Scenario: Preserving integer precision

- **WHEN** `9223372036854775807` (Long.MAX_VALUE) is parsed
- **THEN** the same integer value is returned without losing precision

#### Scenario: Fractions and exponent notation

- **WHEN** `3.14` and `1.0e10` are parsed
- **THEN** the corresponding Double values are returned

### Requirement: Rejecting invalid input

When the parser receives invalid JSON text, it MUST throw an exception containing information
that locates the error, instead of silently returning a broken value.
Input with extra text after the value MUST also be treated as invalid.

#### Scenario: Truncated input

- **WHEN** `{"success":tru` is parsed
- **THEN** an exception is thrown, and its message identifies the invalid spot (position or nearby content)

#### Scenario: Trailing garbage

- **WHEN** `{} extra` is parsed
- **THEN** an exception is thrown

### Requirement: Writing JSON

The writer MUST convert values (object / array / string / number / boolean / null) into
RFC 8259 compliant JSON text. `"`, `\` and the control characters U+0000 to U+001F
in strings MUST always be escaped.

#### Scenario: Generating a request body

- **WHEN** values corresponding to a SQL string and a parameter array (including strings, numbers and null) are written
- **THEN** RFC 8259 compliant JSON text is generated that a standard JSON parser can restore to the original structure

#### Scenario: Escaping control characters

- **WHEN** a string containing a newline, a tab and U+0001 is written
- **THEN** they are output in escaped form (`\n` `\t` `` etc.) and no raw control characters appear in the output

### Requirement: Round-trip preservation

For any value v, parsing the written JSON text again MUST yield a result
equal to v. This property MUST be verifiable
with property-based tests.

#### Scenario: Parse, write, parse yields the same value

- **WHEN** randomly generated values (including nesting, Unicode strings and boundary numbers) are written and the output is parsed again
- **THEN** a value equal to the original is obtained

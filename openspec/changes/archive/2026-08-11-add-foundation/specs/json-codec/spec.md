# json-codec delta spec

## Purpose

Defines the behavior of a minimal JSON parser/writer, specialized for the JSON structure of D1, that
reads and writes the response and request bodies of the Cloudflare D1 HTTP API without external
libraries.

## ADDED Requirements

### Requirement: Parsing JSON values

The parser MUST accept JSON text that conforms to RFC 8259 and return the six kinds of JSON values
(object / array / string / number / true or false / null) as the corresponding Kotlin values.
Whitespace (space / tab / LF / CR) before and after a value MUST be ignored.

#### Scenario: Parsing an object shaped like a D1 response

- **WHEN** JSON text with nested objects, arrays, strings, numbers, and booleans is given, such as `{"success":true,"errors":[],"result":[{"results":[{"id":1,"name":"Taro"}]}]}`
- **THEN** a value that preserves the nested structure is returned, and each leaf can be read as its corresponding type (number, string, boolean, null)

#### Scenario: Deeply nested input

- **WHEN** JSON text with arrays and objects nested 100 levels deep is given
- **THEN** parsing succeeds without crashing (stack overflow, etc.)

### Requirement: Interpreting string escapes and Unicode

The parser MUST correctly interpret the escape sequences in JSON strings
(`\"` `\\` `\/` `\b` `\f` `\n` `\r` `\t` `\uXXXX`).
A `\uXXXX` surrogate pair MUST be restored as a single code point.

#### Scenario: Basic escapes

- **WHEN** `"a\"b\\c\nd"` is parsed
- **THEN** the string `a"b\c` + newline + `d` is returned

#### Scenario: Surrogate pairs

- **WHEN** `"😀"` (the surrogate pair of the emoji 😀) is parsed
- **THEN** a string consisting of code point U+1F600 is returned

### Requirement: Interpreting numbers

The parser MUST interpret a JSON number according to these rules:
a number with no decimal point or exponent that fits in the Long range is returned as an integer
without losing precision.
Anything else (decimals, exponent notation, outside the Long range) is returned as a Double.

#### Scenario: Preserving integer precision

- **WHEN** `9223372036854775807` (Long.MAX_VALUE) is parsed
- **THEN** the same integer value is returned without losing precision

#### Scenario: Decimals and exponent notation

- **WHEN** `3.14` and `1.0e10` are parsed
- **THEN** the corresponding Double value is returned for each

### Requirement: Rejecting invalid input

When given invalid JSON text, the parser MUST throw an exception that carries enough information to
locate the error, rather than silently returning a corrupted value.
Input with extra text after the value MUST also be treated as invalid.

#### Scenario: Truncated input

- **WHEN** `{"success":tru` is parsed
- **THEN** an exception is thrown, and its message identifies the invalid spot (position or nearby content)

#### Scenario: Trailing garbage

- **WHEN** `{} extra` is parsed
- **THEN** an exception is thrown

### Requirement: Writing JSON

The writer MUST convert values (object / array / string / number / boolean / null) into JSON text
that conforms to RFC 8259. `"`, `\`, and the control characters U+0000-U+001F in strings MUST
always be escaped.

#### Scenario: Generating a request body

- **WHEN** a value equivalent to an SQL string and a parameter array (containing strings, numbers, and null) is written
- **THEN** JSON text conforming to RFC 8259 is produced, and a standard JSON parser can restore the original structure from it

#### Scenario: Escaping control characters

- **WHEN** a string containing a newline, a tab, and U+0001 is written
- **THEN** they are output in escaped form (`\n` `\t` ``, etc.), and no raw control characters appear in the output

### Requirement: Round-trip preservation

For any value v, parsing the written JSON text again MUST yield a value equal to v.
This property MUST be verifiable by property-based tests.

#### Scenario: Parse → write → parse equality

- **WHEN** a randomly generated value (including nesting, Unicode strings, and boundary numbers) is written and the output is parsed again
- **THEN** a value equal to the original is obtained

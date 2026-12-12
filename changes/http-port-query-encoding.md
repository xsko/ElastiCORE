### Bug Fixes (HTTP port runtime - query values)

#### The port runtime's WebClient calls send each query value as it was given, and a GET sends no body
- Why (issue 517): `HttpApiClient` put the query values into the URI template itself. WebClient's default encoding
  then left `+` alone, so the server read it as a space:
  - `a+b@example.com` arrived as `a b@example.com`, and `+8210...` as ` 8210...`;
  - a value with `{x}` in it threw `Not enough variable values available to expand 'x'`.

  Outside GET the value the port proxy had already encoded was encoded again: `a+b c%d` arrived as
  `a%2Bb%20c%25d`. A GET also sent its object a second time, as a JSON body.
- After:
  - The values the path carries are decoded once, as the GET branch already did. The object's values are not
    encoded, so they are not decoded.
  - Every value goes in as a URI variable (`HttpApiClient.withQuery`), which encodes it strictly: `+` as `%2B`,
    `{` as `%7B`, `%` once, as a Spring HTTP service client (`httpPort: spring`) encodes it.
  - A GET carries its object in the query only.
  - The object of any other method is still the body.
  - A GET body could only repeat the query: an object with a nested value cannot become a query
    (`getQueryParamConvert`), so it never reached the body either.
  - A `%` written in the endpoint's URL that is not an encoding (`/report?fmt=%Y-%m`) is sent as written, as before.
- Not changed: a multipart port (`@contentType`) still goes through RestTemplate with the query the proxy encoded,
  and `HttpApiClient.exchangeForFlux`, which the port proxy does not call, still puts values into the template.
- Checked: `PortRequestEncodingTest`, through the runtime proxy against a local server:
  - a GET with `a&b=c+d e/f?g#h%i`, `a+b@example.com`, `+8210`, `ab+/cd==`, `{x}`, `{"k":1}` and `%41`: each read
    by the server as given, with an empty body;
  - a query written in the endpoint's URL (`/find?fixed=a+b%2Bc`) arrives as `a b+c`, as before;
  - a DELETE with `a+b c%d`;
  - a GET with a DTO: its fields in the query, no body;
  - a POST: the body unchanged;
  - a POST to `/report?fmt=%Y-%m`: `fmt` arrives as `%Y-%m`.

  The first five fail on the code before the change; the last passes there too and keeps that behaviour.
- Files: `HttpApiClient.java`, `PortRequestEncodingTest.java`.

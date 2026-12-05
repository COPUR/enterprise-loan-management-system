# Step aliases for the v1.1 transition (generated)

New = v1.1 pattern (behave/parse) and its Cucumber expression. Old = v1.0 pattern(s) that must keep matching until v1.2, as behave pattern and Java regex.
Custom Cucumber parameter types to register: {money} `\d+(?:\.\d+)? (?:AED|TRY)`, {outcome} `accepted|forbidden|rejected as a conflict|rejected|unauthenticated|declined`, {entity}, {role}, {energy}, {percent}, and one type per verb pair (for example {pays} `pays|has paid`). See `steps/types_lib.py` and `tools/steplib.py` (VERBS, ENUMS).

## `CDR "{cdr:Q}" has been billed`

- Cucumber expression: `CDR {string} has been billed`
- Old (behave): `a CDR "{a1:Q}" was billed`
- Old (Java regex): `^a CDR "([^"]*)" was billed$`

## `EVSE "{evse:Q}" publishes an ad-hoc tariff of {amount:Money} per kWh`

- Cucumber expression: `EVSE {string} publishes an ad-hoc tariff of {money} per kWh`
- Old (behave): `EVSE "{a1:Q}" publishes an ad-hoc tariff of "{a2:Q}" {a3:N} per kWh`
- Old (Java regex): `^EVSE "([^"]*)" publishes an ad-hoc tariff of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) per kWh$`

## `LFI "{lfi:Q}" holds {amount:Money} in Digital Dirham`

- Cucumber expression: `LFI {string} holds {money} in Digital Dirham`
- Old (behave): `LFI "{a1:Q}" holds "{a2:Q}" {a3:N} in Digital Dirham`
- Old (Java regex): `^LFI "([^"]*)" holds "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) in Digital Dirham$`

## `TPP "{tpp:Q}" is registered with role "{role_name:Q}"`

- Cucumber expression: `TPP {string} is registered with role {string}`
- Old (behave): `a TPP client "{a1:Q}" is registered with role "{a2:Q}"`
- Old (Java regex): `^a TPP client "([^"]*)" is registered with role "([^"]*)"$`

## `a comment has been classified as "{value:Q}"`

- Cucumber expression: `a comment has been classified as {string}`
- Old (behave): `a comment classified as "{a1:Q}"`
- Old (Java regex): `^a comment classified as "([^"]*)"$`

## `a guest receipt for {amount:Money} is available`

- Cucumber expression: `a guest receipt for {money} is available`
- Old (behave): `a guest receipt for "{a1:Q}" {a2:N} is available`
- Old (Java regex): `^a guest receipt for "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) is available$`

## `a murabaha contract with a markup of {amount:Money} {act:IsPrepared}`

- Cucumber expression: `a murabaha contract with a markup of {money} {isPrepared}`
- Old (behave): `a murabaha contract with markup "{a1:Q}" {a2:N} is prepared`
- Old (Java regex): `^a murabaha contract with markup "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) is prepared$`

## `a pre-contract disclosure is requested for {amount:Money} at a monthly rate of {rate:Percent} over {n:d} months`

- Cucumber expression: `a pre-contract disclosure is requested for {money} at a monthly rate of {percent} over {int} months`
- Old (behave): `a disclosure is requested for "{a1:Q}" {a2:N} at monthly rate "{a3:Q}" over {a4:N} months`
- Old (Java regex): `^a disclosure is requested for "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) at monthly rate "([^"]*)" over (-?\d+(?:\.\d+)?x?|AED|TRY) months$`

## `address "{address:Q}" has not confirmed double opt-in`

- Cucumber expression: `address {string} has not confirmed double opt-in`
- Old (behave): `"{a1:Q}" has not confirmed double opt-in`
- Old (Java regex): `^"([^"]*)" has not confirmed double opt-in$`

## `address "{address:Q}" is suppressed`

- Cucumber expression: `address {string} is suppressed`
- Old (behave): `"{a1:Q}" is on the suppression list`
- Old (Java regex): `^"([^"]*)" is on the suppression list$`

## `an audit record is written for decision "{decision:Q}"`

- Cucumber expression: `an audit record is written for decision {string}`
- Old (behave): `an audit event is recorded for decision "{a1:Q}"`
- Old (Java regex): `^an audit event is recorded for decision "([^"]*)"$`

## `an eMAID is bound to vehicle "{vehicle:Q}"`

- Cucumber expression: `an eMAID is bound to vehicle {string}`
- Old (behave): `an eMAID is generated and bound to vehicle "{a1:Q}"`
- Old (Java regex): `^an eMAID is generated and bound to vehicle "([^"]*)"$`

## `any late charge is recorded as a charity donation, not as income`

- Cucumber expression: `any late charge is recorded as a charity donation, not as income`
- Old (behave): `any late charge is recorded as a charity donation, not income`
- Old (Java regex): `^any late charge is recorded as a charity donation, not income$`

## `channel "{channel:Q}" is in mode "{value:Q}"`

- Cucumber expression: `channel {string} is in mode {string}`
- Old (behave): `publishing mode is "{a1:Q}" for channel "{a2:Q}"`
- Old (Java regex): `^publishing mode is "([^"]*)" for channel "([^"]*)"$`

## `customer "{party:Q}" funds wallet "{wallet_ref:Q}" with {amount:Money} from deposit account "{account_ref:Q}"`

- Cucumber expression: `customer {string} funds wallet {string} with {money} from deposit account {string}`
- Old (behave): `user "{a1:Q}" funds wallet "{a2:Q}" with "{a3:Q}" {a4:N} from deposit account "{a5:Q}"`
- Old (Java regex): `^user "([^"]*)" funds wallet "([^"]*)" with "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) from deposit account "([^"]*)"$`

## `customer "{party:Q}" {act:Authorises} VRP consent "{consent_ref:Q}" with a per-payment cap of {amount:Money} and a monthly cap of {amount2:Money}`

- Cucumber expression: `customer {string} {authorises} VRP consent {string} with a per-payment cap of {money} and a monthly cap of {money}`
- Old (behave): `a VRP consent "{a1:Q}" is authorised with per-payment cap "{a2:Q}" {a3:N} and monthly cap "{a4:Q}" {a5:N}`
- Old (Java regex): `^a VRP consent "([^"]*)" is authorised with per-payment cap "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) and monthly cap "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `customer "{party:Q}" {act:Authorises} consent "{consent_ref:Q}"`

- Cucumber expression: `customer {string} {authorises} consent {string}`
- Old (behave): `consent "{a1:Q}" is authorised for customer "{a2:Q}"`
- Old (Java regex): `^consent "([^"]*)" is authorised for customer "([^"]*)"$`
- Old (behave): `customer "{a1:Q}" authorises consent "{a2:Q}" at the LFI`
- Old (Java regex): `^customer "([^"]*)" authorises consent "([^"]*)" at the LFI$`

## `customer "{party:Q}" {act:Authorises} consent "{consent_ref:Q}" for "{what:Q}" only`

- Cucumber expression: `customer {string} {authorises} consent {string} for {string} only`
- Old (behave): `consent "{a1:Q}" is authorised for customer "{a2:Q}" with permissions "{a3:Q}"`
- Old (Java regex): `^consent "([^"]*)" is authorised for customer "([^"]*)" with permissions "([^"]*)"$`

## `customer "{party:Q}" {act:Authorises} defined-schedule consent "{consent_ref:Q}" with instalments due on "{on_value:Q}"`

- Cucumber expression: `customer {string} {authorises} defined-schedule consent {string} with instalments due on {string}`
- Old (behave): `a defined-schedule consent "{a1:Q}" with instalments on "{a2:Q}"`
- Old (Java regex): `^a defined-schedule consent "([^"]*)" with instalments on "([^"]*)"$`

## `customer "{party:Q}" {act:Authorises} payment consent "{consent_ref:Q}" with a limit of {amount:Money}`

- Cucumber expression: `customer {string} {authorises} payment consent {string} with a limit of {money}`
- Old (behave): `payment consent "{a1:Q}" is authorised for customer "{a2:Q}" with a limit of "{a3:Q}" {a4:N}`
- Old (Java regex): `^payment consent "([^"]*)" is authorised for customer "([^"]*)" with a limit of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `customer "{party:Q}" {act:Opens} Digital Dirham wallet "{wallet_ref:Q}"`

- Cucumber expression: `customer {string} {opens} Digital Dirham wallet {string}`
- Old (behave): `user "{a1:Q}" opens a Digital Dirham wallet "{a2:Q}"`
- Old (Java regex): `^user "([^"]*)" opens a Digital Dirham wallet "([^"]*)"$`

## `data access under consent "{consent_ref:Q}" is forbidden`

- Cucumber expression: `data access under consent {string} is forbidden`
- Old (behave): `a data request under consent "{a1:Q}" is rejected with status {a2:N}`
- Old (Java regex): `^a data request under consent "([^"]*)" is rejected with status (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `deposit account "{account_ref:Q}" is {direction:Direction} {amount:Money}`

- Cucumber expression: `deposit account {string} is {direction} {money}`
- Old (behave): `deposit account "{a1:Q}" is credited "{a2:Q}" {a3:N}`
- Old (Java regex): `^deposit account "([^"]*)" is credited "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`
- Old (behave): `deposit account "{a1:Q}" is debited "{a2:Q}" {a3:N}`
- Old (Java regex): `^deposit account "([^"]*)" is debited "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `domain event "{topic:Q}" is recorded for wallet "{wallet_ref:Q}"`

- Cucumber expression: `domain event {string} is recorded for wallet {string}`
- Old (behave): `a domain event "{a1:Q}" is recorded for wallet "{a2:Q}"`
- Old (Java regex): `^a domain event "([^"]*)" is recorded for wallet "([^"]*)"$`

## `driver "{party:Q}" has a wallet spend cap of {amount:Money} per day`

- Cucumber expression: `driver {string} has a wallet spend cap of {money} per day`
- Old (behave): `driver "{a1:Q}" has a wallet spend cap of "{a2:Q}" {a3:N} per day`
- Old (Java regex): `^driver "([^"]*)" has a wallet spend cap of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) per day$`

## `driver "{party:Q}" {act:Revokes} consent for purpose "{purpose:Q}"`

- Cucumber expression: `driver {string} {revokes} consent for purpose {string}`
- Old (behave): `driver "{a1:Q}" revokes the consent for purpose "{a2:Q}"`
- Old (Java regex): `^driver "([^"]*)" revokes the consent for purpose "([^"]*)"$`

## `engagement is collected for publication "{publication:Q}"`

- Cucumber expression: `engagement is collected for publication {string}`
- Old (behave): `the scheduled engagement collection runs for publication "{a1:Q}"`
- Old (Java regex): `^the scheduled engagement collection runs for publication "([^"]*)"$`

## `events "{topics:Q}" are emitted in that order`

- Cucumber expression: `events {string} are emitted in that order`
- Old (behave): `events "{a1:Q}" are published in order`
- Old (Java regex): `^events "([^"]*)" are published in order$`

## `exactly one event "{topic:Q}" is emitted for "{what:Q}"`

- Cucumber expression: `exactly one event {string} is emitted for {string}`
- Old (behave): `exactly one event "{a1:Q}" is published for key "{a2:Q}"`
- Old (Java regex): `^exactly one event "([^"]*)" is published for key "([^"]*)"$`

## `instalment {n:d} of case "{case_ref:Q}" is {n2:d} days late`

- Cucumber expression: `instalment {int} of case {string} is {int} days late`
- Old (behave): `instalment {a1:N} of "{a2:Q}" is {a3:N} days late`
- Old (Java regex): `^instalment (-?\d+(?:\.\d+)?x?|AED|TRY) of "([^"]*)" is (-?\d+(?:\.\d+)?x?|AED|TRY) days late$`

## `loan "{loan_ref:Q}" of {amount:Money} over {n:d} months has been disbursed`

- Cucumber expression: `loan {string} of {money} over {int} months has been disbursed`
- Old (behave): `loan "{a1:Q}" of "{a2:Q}" {a3:N} over {a4:N} months is disbursed`
- Old (Java regex): `^loan "([^"]*)" of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) over (-?\d+(?:\.\d+)?x?|AED|TRY) months is disbursed$`

## `main video "{video_ref:Q}" with {n:d} news segments {act:IsRendered}`

- Cucumber expression: `main video {string} with {int} news segments {isRendered}`
- Old (behave): `a rendered main video "{a1:Q}" with {a2:N} news segments exists`
- Old (Java regex): `^a rendered main video "([^"]*)" with (-?\d+(?:\.\d+)?x?|AED|TRY) news segments exists$`

## `mandate "{mandate_ref:Q}" is revoked before signature`

- Cucumber expression: `mandate {string} is revoked before signature`
- Old (behave): `the mandate "{a1:Q}" is revoked before signature`
- Old (Java regex): `^the mandate "([^"]*)" is revoked before signature$`

## `mandate "{mandate_ref:Q}" lets agent "{agent_ref:Q}" spend up to {amount:Money} per transaction and {amount2:Money} per day`

- Cucumber expression: `mandate {string} lets agent {string} spend up to {money} per transaction and {money} per day`
- Old (behave): `a family mandate "{a1:Q}" for agent "{a2:Q}" with per-transaction cap "{a3:Q}" {a4:N} and daily cap "{a5:Q}" {a6:N}`
- Old (Java regex): `^a family mandate "([^"]*)" for agent "([^"]*)" with per-transaction cap "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) and daily cap "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `murabaha case "{case_ref:Q}" has been signed with {n:d} instalments of {amount:Money}`

- Cucumber expression: `murabaha case {string} has been signed with {int} instalments of {money}`
- Old (behave): `a signed murabaha "{a1:Q}" with {a2:N} instalments of "{a3:Q}" {a4:N}`
- Old (Java regex): `^a signed murabaha "([^"]*)" with (-?\d+(?:\.\d+)?x?|AED|TRY) instalments of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `no cached account data remains for consent "{consent_ref:Q}"`

- Cucumber expression: `no cached account data remains for consent {string}`
- Old (behave): `the cache holds no entry for consent "{a1:Q}"`
- Old (Java regex): `^the cache holds no entry for consent "([^"]*)"$`

## `no email is sent to addresses "{addresses:Q}"`

- Cucumber expression: `no email is sent to addresses {string}`
- Old (behave): `no email is sent to "{a1:Q}" or "{a2:Q}"`
- Old (Java regex): `^no email is sent to "([^"]*)" or "([^"]*)"$`

## `no external "{value:Q}" service is called`

- Cucumber expression: `no external {string} service is called`
- Old (behave): `no outbound call to an external TTS service is made`
- Old (Java regex): `^no outbound call to an external TTS service is made$`

## `nothing is posted to channel "{channel:Q}"`

- Cucumber expression: `nothing is posted to channel {string}`
- Old (behave): `no post is sent to the X API`
- Old (Java regex): `^no post is sent to the X API$`
- Old (behave): `no reply is sent to the platform API`
- Old (Java regex): `^no reply is sent to the platform API$`

## `offers from "{from_ref:Q}" have been received`

- Cucumber expression: `offers from {string} have been received`
- Old (behave): `offers from "{a1:Q}" are received`
- Old (Java regex): `^offers from "([^"]*)" are received$`

## `payments totalling {amount:Money} have been made under consent "{consent_ref:Q}" this month`

- Cucumber expression: `payments totalling {money} have been made under consent {string} this month`
- Old (behave): `payments of "{a1:Q}" {a2:N} were made under consent "{a3:Q}" this month`
- Old (Java regex): `^payments of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) were made under consent "([^"]*)" this month$`

## `platform "{platform:Q}" is rate-limiting requests`

- Cucumber expression: `platform {string} is rate-limiting requests`
- Old (behave): `platform "{a1:Q}" answers with status {a2:N}`
- Old (Java regex): `^platform "([^"]*)" answers with status (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `provisioning is requested for vehicle "{vehicle:Q}" without a signed contract`

- Cucumber expression: `provisioning is requested for vehicle {string} without a signed contract`
- Old (behave): `the agent requests provisioning for vehicle "{a1:Q}" without a signed contract`
- Old (Java regex): `^the agent requests provisioning for vehicle "([^"]*)" without a signed contract$`

## `shopper "{party:Q}" has a BNPL limit of {amount:Money}`

- Cucumber expression: `shopper {string} has a BNPL limit of {money}`
- Old (behave): `shopper "{a1:Q}" has a BNPL limit of "{a2:Q}" {a3:N}`
- Old (Java regex): `^shopper "([^"]*)" has a BNPL limit of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `shopper "{party:Q}" has received loan offers {n:d} days ago`

- Cucumber expression: `shopper {string} has received loan offers {int} days ago`
- Old (behave): `shopper "{a1:Q}" received offers {a2:N} days ago`
- Old (Java regex): `^shopper "([^"]*)" received offers (-?\d+(?:\.\d+)?x?|AED|TRY) days ago$`

## `shopper "{party:Q}" owns wallet "{wallet_ref:Q}"`

- Cucumber expression: `shopper {string} owns wallet {string}`
- Old (behave): `shopper "{a1:Q}" owns active wallet "{a2:Q}"`
- Old (Java regex): `^shopper "([^"]*)" owns active wallet "([^"]*)"$`

## `shopper "{party:Q}" {act:Buys} for {amount:Money} in {n:d} instalments on the BNPL limit`

- Cucumber expression: `shopper {string} {buys} for {money} in {int} instalments on the BNPL limit`
- Old (behave): `shopper "{a1:Q}" buys for "{a2:Q}" {a3:N} in {a4:N} instalments on the BNPL limit`
- Old (Java regex): `^shopper "([^"]*)" buys for "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) in (-?\d+(?:\.\d+)?x?|AED|TRY) instalments on the BNPL limit$`

## `shopper "{party:Q}" {act:Pays} {amount:Money} at checkout from wallet "{wallet_ref:Q}" for order "{order_ref:Q}"`

- Cucumber expression: `shopper {string} {pays} {money} at checkout from wallet {string} for order {string}`
- Old (behave): `shopper "{a1:Q}" pays "{a2:Q}" {a3:N} at checkout from wallet "{a4:Q}" for order "{a5:Q}"`
- Old (Java regex): `^shopper "([^"]*)" pays "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) at checkout from wallet "([^"]*)" for order "([^"]*)"$`

## `shopper "{party:Q}" {act:Requests} loan offers for {amount:Money} over {n:d} months {consent_mode:WithWithout} data-sharing consent`

- Cucumber expression: `shopper {string} {requests} loan offers for {money} over {int} months {withWithout} data-sharing consent`
- Old (behave): `shopper "{a1:Q}" requests loan offers for "{a2:Q}" {a3:N} over {a4:N} months with data-sharing consent`
- Old (Java regex): `^shopper "([^"]*)" requests loan offers for "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) over (-?\d+(?:\.\d+)?x?|AED|TRY) months with data-sharing consent$`
- Old (behave): `shopper "{a1:Q}" requests loan offers for "{a2:Q}" {a3:N} over {a4:N} months without data-sharing consent`
- Old (Java regex): `^shopper "([^"]*)" requests loan offers for "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) over (-?\d+(?:\.\d+)?x?|AED|TRY) months without data-sharing consent$`

## `shopper "{party:Q}" {act:TopsUp} wallet "{wallet_ref:Q}" with {amount:Money} by card as top-up "{topup_ref:Q}"`

- Cucumber expression: `shopper {string} {topsUp} wallet {string} with {money} by card as top-up {string}`
- Old (behave): `shopper "{a1:Q}" tops up wallet "{a2:Q}" with "{a3:Q}" {a4:N} by card with idempotency key "{a5:Q}"`
- Old (Java regex): `^shopper "([^"]*)" tops up wallet "([^"]*)" with "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) by card with idempotency key "([^"]*)"$`

## `source "{source:Q}" disallows path "{path:Q}" for crawlers`

- Cucumber expression: `source {string} disallows path {string} for crawlers`
- Old (behave): `source "{a1:Q}" disallows path "{a2:Q}" in robots.txt`
- Old (Java regex): `^source "([^"]*)" disallows path "([^"]*)" in robots\.txt$`

## `sources "{sources:Q}" are registered with test content`

- Cucumber expression: `sources {string} are registered with test content`
- Old (behave): `sources "{a1:Q}" are registered with stub content`
- Old (Java regex): `^sources "([^"]*)" are registered with stub content$`

## `subdomain "{subdomain:Q}" has weight {x:Decimal} and engagement {x2:Decimal} times the average this week`

- Cucumber expression: `subdomain {string} has weight {bigdecimal} and engagement {bigdecimal} times the average this week`
- Old (behave): `subdomain "{a1:Q}" has weight {a2:N} and engagement {a3:N} the average this week`
- Old (Java regex): `^subdomain "([^"]*)" has weight (-?\d+(?:\.\d+)?x?|AED|TRY) and engagement (-?\d+(?:\.\d+)?x?|AED|TRY) the average this week$`

## `the "{dependency:Q}" acceptance stack is running`

- Cucumber expression: `the {string} acceptance stack is running`
- Old (behave): `the "{a1:Q}" acceptance stack is running in Testcontainers`
- Old (Java regex): `^the "([^"]*)" acceptance stack is running in Testcontainers$`

## `the TPP agent checks payee "{payee:Q}" for IBAN "{iban:Q}"`

- Cucumber expression: `the TPP agent checks payee {string} for IBAN {string}`
- Old (behave): `the agent checks payee "{a1:Q}" for IBAN "{a2:Q}"`
- Old (Java regex): `^the agent checks payee "([^"]*)" for IBAN "([^"]*)"$`

## `the TPP agent presents an access token that is not sender-constrained`

- Cucumber expression: `the TPP agent presents an access token that is not sender-constrained`
- Old (behave): `the agent calls the consent API with a bearer token that is not sender-constrained`
- Old (Java regex): `^the agent calls the consent API with a bearer token that is not sender-constrained$`

## `the TPP agent {act:Pays} {amount:Money} under consent "{consent_ref:Q}" as payment "{payment_ref:Q}"`

- Cucumber expression: `the TPP agent {pays} {money} under consent {string} as payment {string}`
- Old (behave): `the agent submits a payment of "{a1:Q}" {a2:N} under consent "{a3:Q}" with idempotency key "{a4:Q}"`
- Old (Java regex): `^the agent submits a payment of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) under consent "([^"]*)" with idempotency key "([^"]*)"$`

## `the TPP agent {act:Reads} the accounts under consent "{consent_ref:Q}"`

- Cucumber expression: `the TPP agent {reads} the accounts under consent {string}`
- Old (behave): `accounts for consent "{a1:Q}" are cached`
- Old (Java regex): `^accounts for consent "([^"]*)" are cached$`
- Old (behave): `the agent reads accounts under consent "{a1:Q}"`
- Old (Java regex): `^the agent reads accounts under consent "([^"]*)"$`

## `the TPP agent {act:Reads} the {data:AisData} of account "{account_ref:Q}" under consent "{consent_ref:Q}"`

- Cucumber expression: `the TPP agent {reads} the {aisData} of account {string} under consent {string}`
- Old (behave): `the agent reads balances of account "{a1:Q}" under consent "{a2:Q}"`
- Old (Java regex): `^the agent reads balances of account "([^"]*)" under consent "([^"]*)"$`
- Old (behave): `the agent reads transactions of account "{a1:Q}" under consent "{a2:Q}"`
- Old (Java regex): `^the agent reads transactions of account "([^"]*)" under consent "([^"]*)"$`

## `the TPP agent {act:Requests} consent "{consent_ref:Q}" for "{what:Q}" valid for {n:d} days`

- Cucumber expression: `the TPP agent {requests} consent {string} for {string} valid for {int} days`
- Old (behave): `the agent requests consent "{a1:Q}" with permissions "{a2:Q}" valid for {a3:N} days`
- Old (Java regex): `^the agent requests consent "([^"]*)" with permissions "([^"]*)" valid for (-?\d+(?:\.\d+)?x?|AED|TRY) days$`

## `the account list includes account "{account_ref:Q}"`

- Cucumber expression: `the account list includes account {string}`
- Old (behave): `the accounts response lists account "{a1:Q}"`
- Old (Java regex): `^the accounts response lists account "([^"]*)"$`

## `the agent {act:Requests} murabaha financing for a "{asset:Q}" costing {amount:Money} under mandate "{mandate_ref:Q}"`

- Cucumber expression: `the agent {requests} murabaha financing for a {string} costing {money} under mandate {string}`
- Old (behave): `the agent requests murabaha financing for asset "{a1:Q}" costing "{a2:Q}" {a3:N} under mandate "{a4:Q}"`
- Old (Java regex): `^the agent requests murabaha financing for asset "([^"]*)" costing "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) under mandate "([^"]*)"$`

## `the amount due for instalment {n:d} is {amount:Money}`

- Cucumber expression: `the amount due for instalment {int} is {money}`
- Old (behave): `the amount due for instalment {a1:N} is "{a2:Q}" {a3:N}`
- Old (Java regex): `^the amount due for instalment (-?\d+(?:\.\d+)?x?|AED|TRY) is "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the available balance of account "{account_ref:Q}" is reported in "{value:Q}"`

- Cucumber expression: `the available balance of account {string} is reported in {string}`
- Old (behave): `the available balance of account "{a1:Q}" is returned in "{a2:Q}"`
- Old (Java regex): `^the available balance of account "([^"]*)" is returned in "([^"]*)"$`

## `the borrower {act:Pays} {amount:Money} towards loan "{loan_ref:Q}"`

- Cucumber expression: `the borrower {pays} {money} towards loan {string}`
- Old (behave): `the borrower pays "{a1:Q}" {a2:N} towards loan "{a3:Q}"`
- Old (Java regex): `^the borrower pays "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) towards loan "([^"]*)"$`

## `the card of shopper "{party:Q}" will be declined`

- Cucumber expression: `the card of shopper {string} will be declined`
- Old (behave): `the shopper's card declines`
- Old (Java regex): `^the shopper's card declines$`

## `the central bank burns {amount:Money} from LFI "{lfi:Q}"`

- Cucumber expression: `the central bank burns {money} from LFI {string}`
- Old (behave): `the central bank burns "{a1:Q}" {a2:N} from LFI "{a3:Q}"`
- Old (Java regex): `^the central bank burns "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) from LFI "([^"]*)"$`

## `the central bank {act:Mints} {amount:Money} to LFI "{lfi:Q}"`

- Cucumber expression: `the central bank {mints} {money} to LFI {string}`
- Old (behave): `the central bank mints "{a1:Q}" {a2:N} to LFI "{a3:Q}"`
- Old (Java regex): `^the central bank mints "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) to LFI "([^"]*)"$`

## `the channels are listed`

- Cucumber expression: `the channels are listed`
- Old (behave): `the channel list is read`
- Old (Java regex): `^the channel list is read$`

## `the charge point {act:Requests} authorisation for eMAID "{emaid:Q}"`

- Cucumber expression: `the charge point {requests} authorisation for eMAID {string}`
- Old (behave): `the charge point requests real-time authorisation for eMAID "{a1:Q}"`
- Old (Java regex): `^the charge point requests real-time authorisation for eMAID "([^"]*)"$`

## `the collection for platform "{platform:Q}" is rescheduled`

- Cucumber expression: `the collection for platform {string} is rescheduled`
- Old (behave): `the pull for platform "{a1:Q}" is rescheduled`
- Old (Java regex): `^the pull for platform "([^"]*)" is rescheduled$`

## `the compliance officer unfreezes wallet "{wallet_ref:Q}"`

- Cucumber expression: `the compliance officer unfreezes wallet {string}`
- Old (behave): `compliance unfreezes wallet "{a1:Q}"`
- Old (Java regex): `^compliance unfreezes wallet "([^"]*)"$`

## `the compliance officer {act:Freezes} wallet "{wallet_ref:Q}" for reason "{reason:Q}"`

- Cucumber expression: `the compliance officer {freezes} wallet {string} for reason {string}`
- Old (behave): `compliance freezes wallet "{a1:Q}" with reason "{a2:Q}"`
- Old (Java regex): `^compliance freezes wallet "([^"]*)" with reason "([^"]*)"$`

## `the consent of driver "{party:Q}" is "{value:Q}" and today's spend is {amount:Money}`

- Cucumber expression: `the consent of driver {string} is {string} and today's spend is {money}`
- Old (behave): `driver "{a1:Q}" consent state is "{a2:Q}" and today's spend is "{a3:Q}" {a4:N}`
- Old (Java regex): `^driver "([^"]*)" consent state is "([^"]*)" and today's spend is "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the creditor refunds payment "{payment_ref:Q}"`

- Cucumber expression: `the creditor refunds payment {string}`
- Old (behave): `the merchant refunds payment "{a1:Q}"`
- Old (Java regex): `^the merchant refunds payment "([^"]*)"$`

## `the customer {act:Pays} instalment {n:d} of case "{case_ref:Q}"`

- Cucumber expression: `the customer {pays} instalment {int} of case {string}`
- Old (behave): `the customer pays instalment {a1:N} of "{a2:Q}"`
- Old (Java regex): `^the customer pays instalment (-?\d+(?:\.\d+)?x?|AED|TRY) of "([^"]*)"$`

## `the emitted event "{topic:Q}" has "{value:Q}" set to "{value2:Q}"`

- Cucumber expression: `the emitted event {string} has {string} set to {string}`
- Old (behave): `the event "{a1:Q}" carries "{a2:Q}" = "{a3:Q}"`
- Old (Java regex): `^the event "([^"]*)" carries "([^"]*)" = "([^"]*)"$`

## `the guest {act:PreAuthorises} {amount:Money} by card`

- Cucumber expression: `the guest {preAuthorises} {money} by card`
- Old (behave): `the guest pre-authorises "{a1:Q}" {a2:N} by card`
- Old (Java regex): `^the guest pre-authorises "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) by card$`

## `the merchant refunds {amount:Money} of order "{order_ref:Q}" to wallet "{wallet_ref:Q}"`

- Cucumber expression: `the merchant refunds {money} of order {string} to wallet {string}`
- Old (behave): `the merchant refunds "{a1:Q}" {a2:N} of order "{a3:Q}" to wallet "{a4:Q}"`
- Old (Java regex): `^the merchant refunds "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) of order "([^"]*)" to wallet "([^"]*)"$`

## `the offer from "{from_ref:Q}" can no longer be accepted`

- Cucumber expression: `the offer from {string} can no longer be accepted`
- Old (behave): `accepting the offer from "{a1:Q}" is rejected with status {a2:N}`
- Old (Java regex): `^accepting the offer from "([^"]*)" is rejected with status (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the payment command is dead-lettered`

- Cucumber expression: `the payment command is dead-lettered`
- Old (behave): `the command lands on "{a1:Q}"`
- Old (Java regex): `^the command lands on "([^"]*)"$`

## `the payment command is retried after {n:d} and after {n2:d} minutes`

- Cucumber expression: `the payment command is retried after {int} and after {int} minutes`
- Old (behave): `the command is retried via "{a1:Q}" and "{a2:Q}"`
- Old (Java regex): `^the command is retried via "([^"]*)" and "([^"]*)"$`

## `the payment provider will decline the {stage:PspStage}`

- Cucumber expression: `the payment provider will decline the {pspStage}`
- Old (behave): `the PSP declines the capture`
- Old (Java regex): `^the PSP declines the capture$`
- Old (behave): `the PSP declines the pre-authorisation`
- Old (Java regex): `^the PSP declines the pre-authorisation$`

## `the prepared post has at most {n:d} characters and at most {n2:d} hashtags`

- Cucumber expression: `the prepared post has at most {int} characters and at most {int} hashtags`
- Old (behave): `the prepared post is at most {a1:N} characters and has at most {a2:N} hashtags`
- Old (Java regex): `^the prepared post is at most (-?\d+(?:\.\d+)?x?|AED|TRY) characters and has at most (-?\d+(?:\.\d+)?x?|AED|TRY) hashtags$`

## `the propagation to partner "{partner:Q}" is retried and escalated after {n:d} seconds`

- Cucumber expression: `the propagation to partner {string} is retried and escalated after {int} seconds`
- Old (behave): `the propagation task for "{a1:Q}" is retried and escalated after {a2:N} seconds`
- Old (Java regex): `^the propagation task for "([^"]*)" is retried and escalated after (-?\d+(?:\.\d+)?x?|AED|TRY) seconds$`

## `the publishing agent posts item {n:d} without approval`

- Cucumber expression: `the publishing agent posts item {int} without approval`
- Old (behave): `the agent tries to post item {a1:N} without approval`
- Old (Java regex): `^the agent tries to post item (-?\d+(?:\.\d+)?x?|AED|TRY) without approval$`

## `the quote showed {amount:Money} per kWh before charging started`

- Cucumber expression: `the quote showed {money} per kWh before charging started`
- Old (behave): `the quote shows "{a1:Q}" {a2:N} per kWh before charging starts`
- Old (Java regex): `^the quote shows "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) per kWh before charging starts$`

## `the request has passed Sharia screening`

- Cucumber expression: `the request has passed Sharia screening`
- Old (behave): `the request passes Sharia screening`
- Old (Java regex): `^the request passes Sharia screening$`

## `the request is {outcome:Outcome}`

- Cucumber expression: `the request is {outcome}`
- Old (behave): `the response status is {a1:N}`
- Old (Java regex): `^the response status is (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the retry returns the original outcome without a second side effect`

- Cucumber expression: `the retry returns the original outcome without a second side effect`
- Old (behave): `the replay returns the original result without a second side effect`
- Old (Java regex): `^the replay returns the original result without a second side effect$`

## `the same request is retried`

- Cucumber expression: `the same request is retried`
- Old (behave): `the same request is replayed with idempotency key "{a1:Q}"`
- Old (Java regex): `^the same request is replayed with idempotency key "([^"]*)"$`

## `the schedule instalments sum to {amount:Money}`

- Cucumber expression: `the schedule instalments sum to {money}`
- Old (behave): `the schedule instalments sum to "{a1:Q}" {a2:N}`
- Old (Java regex): `^the schedule instalments sum to "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the session ends with a CDR of {energy:Energy} costing {amount:Money}`

- Cucumber expression: `the session ends with a CDR of {energy} costing {money}`
- Old (behave): `the session ends with a CDR of {a1:N} kWh costing "{a2:Q}" {a3:N}`
- Old (Java regex): `^the session ends with a CDR of (-?\d+(?:\.\d+)?x?|AED|TRY) kWh costing "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the website of source "{source:Q}" is unavailable`

- Cucumber expression: `the website of source {string} is unavailable`
- Old (behave): `source "{a1:Q}" HTML returns status {a2:N}`
- Old (Java regex): `^source "([^"]*)" HTML returns status (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `the {job:Job} runs`

- Cucumber expression: `the {job} runs`
- Old (behave): `the BNPL collection run executes on the first due date`
- Old (Java regex): `^the BNPL collection run executes on the first due date$`
- Old (behave): `the offer expiry job runs`
- Old (Java regex): `^the offer expiry job runs$`

## `the {kind:ResultKind} is "{value:Q}"`

- Cucumber expression: `the {resultKind} is {string}`
- Old (behave): `the confirmation result is "{a1:Q}"`
- Old (Java regex): `^the confirmation result is "([^"]*)"$`
- Old (behave): `the outcome is "{a1:Q}"`
- Old (Java regex): `^the outcome is "([^"]*)"$`
- Old (behave): `the response is a problem detail with type "{a1:Q}"`
- Old (Java regex): `^the response is a problem detail with type "([^"]*)"$`

## `today's newsletter {act:IsAssembled} from the top {n:d} stories by score`

- Cucumber expression: `today's newsletter {isAssembled} from the top {int} stories by score`
- Old (behave): `today's newsletter is assembled with the top {a1:N} stories by score`
- Old (Java regex): `^today's newsletter is assembled with the top (-?\d+(?:\.\d+)?x?|AED|TRY) stories by score$`

## `wallet "{wallet_ref:Q}" can send {amount:Money}`

- Cucumber expression: `wallet {string} can send {money}`
- Old (behave): `wallet "{a1:Q}" can send "{a2:Q}" {a3:N}`
- Old (Java regex): `^wallet "([^"]*)" can send "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `wallet "{wallet_ref:Q}" cannot send money`

- Cucumber expression: `wallet {string} cannot send money`
- Old (behave): `a transfer from wallet "{a1:Q}" is rejected with status {a2:N}`
- Old (Java regex): `^a transfer from wallet "([^"]*)" is rejected with status (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `wallet "{wallet_ref:Q}" does not exist`

- Cucumber expression: `wallet {string} does not exist`
- Old (behave): `no wallet "{a1:Q}" exists`
- Old (Java regex): `^no wallet "([^"]*)" exists$`

## `wallet "{wallet_ref:Q}" has a balance of {amount:Money}`

- Cucumber expression: `wallet {string} has a balance of {money}`
- Old (behave): `wallet "{a1:Q}" has a balance of "{a2:Q}" {a3:N}`
- Old (Java regex): `^wallet "([^"]*)" has a balance of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `wallet "{wallet_ref:Q}" has a holding limit of {amount:Money} and a per-transaction limit of {amount2:Money}`

- Cucumber expression: `wallet {string} has a holding limit of {money} and a per-transaction limit of {money}`
- Old (behave): `wallet "{a1:Q}" has holding limit "{a2:Q}" {a3:N} and per-transaction limit "{a4:Q}" {a5:N}`
- Old (Java regex): `^wallet "([^"]*)" has holding limit "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) and per-transaction limit "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `wallet "{wallet_ref:Q}" is linked to deposit account "{account_ref:Q}" with a holding limit of {amount:Money}`

- Cucumber expression: `wallet {string} is linked to deposit account {string} with a holding limit of {money}`
- Old (behave): `wallet "{a1:Q}" is linked to deposit account "{a2:Q}" with holding limit "{a3:Q}" {a4:N}`
- Old (Java regex): `^wallet "([^"]*)" is linked to deposit account "([^"]*)" with holding limit "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `wallet "{wallet_ref:Q}" receives a transfer of {amount:Money}`

- Cucumber expression: `wallet {string} receives a transfer of {money}`
- Old (behave): `wallet "{a1:Q}" receives a transfer of "{a2:Q}" {a3:N}`
- Old (Java regex): `^wallet "([^"]*)" receives a transfer of "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY)$`

## `wallet "{wallet_ref:Q}" {act:Sends} {amount:Money} to wallet "{wallet_ref2:Q}" as transfer "{transfer_ref:Q}"`

- Cucumber expression: `wallet {string} {sends} {money} to wallet {string} as transfer {string}`
- Old (behave): `wallet "{a1:Q}" transfers "{a2:Q}" {a3:N} to wallet "{a4:Q}" with idempotency key "{a5:Q}"`
- Old (Java regex): `^wallet "([^"]*)" transfers "([^"]*)" (-?\d+(?:\.\d+)?x?|AED|TRY) to wallet "([^"]*)" with idempotency key "([^"]*)"$`

## `{entity:Entity} "{value:Q}" has status "{status:Q}"`

- Cucumber expression: `{entity} {string} has status {string}`
- Old (behave): `payment "{a1:Q}" reaches status "{a2:Q}"`
- Old (Java regex): `^payment "([^"]*)" reaches status "([^"]*)"$`
- Old (behave): `transfer "{a1:Q}" reaches status "{a2:Q}"`
- Old (Java regex): `^transfer "([^"]*)" reaches status "([^"]*)"$`

## `{entity:Entity} "{value:Q}" is in state "{state:Q}"`

- Cucumber expression: `{entity} {string} is in state {string}`
- Old (behave): `consent "{a1:Q}" is in state "{a2:Q}" for customer "{a3:Q}"`
- Old (Java regex): `^consent "([^"]*)" is in state "([^"]*)" for customer "([^"]*)"$`
- Old (behave): `main video "{a1:Q}" failed rendering`
- Old (Java regex): `^main video "([^"]*)" failed rendering$`
- Old (behave): `payment "{a1:Q}" is settled`
- Old (Java regex): `^payment "([^"]*)" is settled$`
- Old (behave): `the Sharia board rule catalogue version "{a1:Q}" is "{a2:Q}"`
- Old (Java regex): `^the Sharia board rule catalogue version "([^"]*)" is "([^"]*)"$`
- Old (behave): `the mandate "{a1:Q}" is active`
- Old (Java regex): `^the mandate "([^"]*)" is active$`
- Old (behave): `the mandate "{a1:Q}" is revoked`
- Old (Java regex): `^the mandate "([^"]*)" is revoked$`
- Old (behave): `wallet "{a1:Q}" is active`
- Old (Java regex): `^wallet "([^"]*)" is active$`

## `{presence:Presence} event "{topic:Q}" is emitted`

- Cucumber expression: `{presence} event {string} is emitted`
- Old (behave): `an event "{a1:Q}" is published`
- Old (Java regex): `^an event "([^"]*)" is published$`
- Old (behave): `an event "{a1:Q}" is published with CloudEvents headers`
- Old (Java regex): `^an event "([^"]*)" is published with CloudEvents headers$`
- Old (behave): `no event "{a1:Q}" is published`
- Old (Java regex): `^no event "([^"]*)" is published$`

## `{role:Role} "{value:Q}" has failed KYC`

- Cucumber expression: `{role} {string} has failed KYC`
- Old (behave): `customer "{a1:Q}" failed KYC`
- Old (Java regex): `^customer "([^"]*)" failed KYC$`

## `{role:Role} "{value:Q}" has passed KYC`

- Cucumber expression: `{role} {string} has passed KYC`
- Old (behave): `customer "{a1:Q}" passed KYC`
- Old (Java regex): `^customer "([^"]*)" passed KYC$`

## `{role:Role} "{value:Q}" has passed KYC at tier "{tier:Q}"`

- Cucumber expression: `{role} {string} has passed KYC at tier {string}`
- Old (behave): `customer "{a1:Q}" passed KYC at tier "{a2:Q}"`
- Old (Java regex): `^customer "([^"]*)" passed KYC at tier "([^"]*)"$`

## Alias conflicts

- `deposit account "{a1:Q}" is debited "{a2:Q}" {a3:N}` is kept on `deposit account "{account_ref:Q}" is {direction:Direction} {amount:Money}`; it also maps to `deposit account "{account_ref:Q}" is not debited` (equivalent with amount 0).

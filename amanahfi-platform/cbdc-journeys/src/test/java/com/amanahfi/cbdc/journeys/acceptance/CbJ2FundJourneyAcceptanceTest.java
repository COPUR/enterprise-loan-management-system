package com.amanahfi.cbdc.journeys.acceptance;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/cbdc_j2_fund_from_deposit_journey.feature")
@ConfigurationParameter(
        key = Constants.GLUE_PROPERTY_NAME,
        value = "com.amanahfi.cbdc.journeys.acceptance"
)
@ConfigurationParameter(
        key = Constants.FILTER_TAGS_PROPERTY_NAME,
        value = "@mvp2 and @CB-J2-FUND"
)
@ConfigurationParameter(
        key = Constants.PLUGIN_PROPERTY_NAME,
        value = "pretty, json:target/cucumber-cb-j2-fund.json, junit:build/test-results/cbdc-j2-fund-cucumber-junit.xml"
)
public class CbJ2FundJourneyAcceptanceTest {
}

package com.amanahfi.cbdc.journeys.acceptance;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/cbdc_j1_citizen_wallet_qr_journey.feature")
@ConfigurationParameter(
        key = Constants.GLUE_PROPERTY_NAME,
        value = "com.amanahfi.cbdc.journeys.acceptance"
)
@ConfigurationParameter(
        key = Constants.PLUGIN_PROPERTY_NAME,
        value = "pretty, json:target/cucumber.json, junit:build/test-results/cbdc-j1-cucumber-junit.xml"
)
public class CbJ1JourneyAcceptanceTest {
}

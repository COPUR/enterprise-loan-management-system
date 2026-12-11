package com.amanahfi.cbdc.journeys.p2p.acceptance;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/06_cb_j4_p2p_freeze.feature")
@ConfigurationParameter(
        key = Constants.GLUE_PROPERTY_NAME,
        value = "com.amanahfi.cbdc.journeys.p2p.acceptance"
)
@ConfigurationParameter(
        key = Constants.FILTER_TAGS_PROPERTY_NAME,
        value = "@mvp4 and @CB-J4-P2P"
)
@ConfigurationParameter(
        key = Constants.PLUGIN_PROPERTY_NAME,
        value = "pretty, json:target/cucumber-cb-j4-p2p.json, junit:build/test-results/cbdc-j4-p2p-cucumber-junit.xml"
)
public class CbJ4P2pFreezeJourneyAcceptanceTest {
}

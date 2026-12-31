package com.amanahfi.cbdc.journeys.rtgs.acceptance;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/13_elms_103_montran_rtgs_readiness.feature")
@ConfigurationParameter(
        key = Constants.GLUE_PROPERTY_NAME,
        value = "com.amanahfi.cbdc.journeys.rtgs.acceptance"
)
@ConfigurationParameter(
        key = Constants.FILTER_TAGS_PROPERTY_NAME,
        value = "@montran-rtgs and @cbdc"
)
@ConfigurationParameter(
        key = Constants.PLUGIN_PROPERTY_NAME,
        value = "pretty, json:target/cucumber-elms-103-montran-rtgs.json, junit:build/test-results/elms-103-montran-rtgs-cucumber-junit.xml"
)
public class Elms103MontranRtgsAcceptanceTest {
}

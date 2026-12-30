package com.amanahfi.cbdc.journeys.jisrkz.acceptance;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/10_elms_101_jisr_kazakhstan_nbk.feature")
@ConfigurationParameter(
        key = Constants.GLUE_PROPERTY_NAME,
        value = "com.amanahfi.cbdc.journeys.jisrkz.acceptance"
)
@ConfigurationParameter(
        key = Constants.FILTER_TAGS_PROPERTY_NAME,
        value = "@jisr-kz and @cbdc"
)
@ConfigurationParameter(
        key = Constants.PLUGIN_PROPERTY_NAME,
        value = "pretty, json:target/cucumber-elms-101-jisr-kz.json, junit:build/test-results/elms-101-jisr-kz-cucumber-junit.xml"
)
public class Elms101JisrKazakhstanAcceptanceTest {
}

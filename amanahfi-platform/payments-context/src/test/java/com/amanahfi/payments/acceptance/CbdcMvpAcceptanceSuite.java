package com.amanahfi.payments.acceptance;

import io.cucumber.junit.platform.engine.Constants;
import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.IncludeTags;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features/cbdc")
@IncludeTags("mvp")
@ConfigurationParameter(
    key = Constants.GLUE_PROPERTY_NAME,
    value = "com.amanahfi.payments.acceptance"
)
@ConfigurationParameter(
    key = Constants.PLUGIN_PROPERTY_NAME,
    value = "pretty, json:target/cucumber.json, junit:build/test-results/cucumber-junit.xml"
)
public class CbdcMvpAcceptanceSuite {
}

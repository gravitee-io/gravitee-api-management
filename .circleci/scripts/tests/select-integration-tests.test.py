#!/usr/bin/env python3
"""Tests of .circleci/scripts/select-integration-tests.py.

Run from anywhere: .circleci/scripts/tests/select-integration-tests.test.py
"""
import importlib.util
import pathlib
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).resolve().parent.parent / "select-integration-tests.py"
spec = importlib.util.spec_from_file_location("selection", SCRIPT)
selection = importlib.util.module_from_spec(spec)
spec.loader.exec_module(selection)

ARTIFACTS = {
    "policy-jwt-1.0.jar": "policy-jwt",
    "policy-mock-1.0.jar": "policy-mock",
    "reactor-kafka-1.0.jar": "reactor-kafka",
    "endpoint-kafka-1.0.jar": "endpoint-kafka",
    "commons-1.0.jar": "commons",
    "tests-sdk-1.0.jar": "tests-sdk",
    "connector-1.0.jar": "connector",
}
PLUGINS = {
    "jwt.version": {"policy-jwt"},
    "mock.version": {"policy-mock"},
    "kafka-reactor.version": {"reactor-kafka"},
    "kafka-endpoint.version": {"endpoint-kafka"},
    "unused.version": {"policy-unused"},
    "connector.version": {"connector"},
}
JDEPS = """
   it.JwtTest                 -> it.Helper                 test-classes
   it.Helper                  -> jwt.JwtPolicy             policy-jwt-1.0.jar
   it.InheritsTest            -> it.JwtTest                test-classes
   it.NestedTest$Inner        -> mock.MockPolicy           policy-mock-1.0.jar
   it.KafkaTest               -> kafka.Reactor             reactor-kafka-1.0.jar
   it.DistributionTest        -> commons.Files             commons-1.0.jar
   it.DistributionTest        -> java.lang.Object          java.base
   it.JwtTest                 -> sdk.GatewayTest           tests-sdk-1.0.jar
"""
SUMMARY = """
reactor-kafka-1.0.jar -> /repo/endpoint-kafka/1.0/endpoint-kafka-1.0.jar
reactor-kafka-1.0.jar -> java.base
tests-sdk-1.0.jar -> /repo/connector/1.0/connector-1.0.jar
"""
TESTS = ["it.DistributionTest", "it.InheritsTest", "it.JwtTest", "it.KafkaTest", "it.NestedTest"]


class SelectionTest(unittest.TestCase):
    def selected(self, *properties, tests=TESTS):
        classes, jars = selection.class_dependencies(JDEPS, ARTIFACTS)
        edges = selection.jar_dependencies(SUMMARY, ARTIFACTS)
        return selection.select(tests, properties, PLUGINS, classes, jars, edges)[0]

    def test_follows_helpers_and_superclasses(self):
        self.assertEqual(self.selected("jwt.version"), ["it.DistributionTest", "it.InheritsTest", "it.JwtTest"])

    def test_counts_what_a_nested_class_uses(self):
        self.assertEqual(self.selected("mock.version"), ["it.DistributionTest", "it.NestedTest"])

    def test_follows_a_plugin_that_uses_another(self):
        self.assertEqual(self.selected("kafka-endpoint.version"), ["it.DistributionTest", "it.KafkaTest"])

    def test_follows_a_plugin_the_sdk_uses(self):
        self.assertEqual(self.selected("connector.version"), ["it.DistributionTest", "it.InheritsTest", "it.JwtTest"])

    def test_adds_up_several_bumps(self):
        self.assertEqual(self.selected("mock.version", "kafka-reactor.version"), ["it.DistributionTest", "it.KafkaTest", "it.NestedTest"])

    def test_keeps_only_the_tests_without_plugin_when_no_test_uses_it(self):
        self.assertEqual(self.selected("unused.version"), ["it.DistributionTest"])

    def test_selects_everything_when_a_version_is_not_the_one_of_a_plugin(self):
        self.assertEqual(self.selected("jwt.version", "spring.version"), TESTS)

    def test_keeps_a_test_jdeps_does_not_know(self):
        self.assertIn("it.UnknownTest", self.selected("jwt.version", tests=[*TESTS, "it.UnknownTest"]))

    def test_reads_the_plugins_from_the_zip_dependencies(self):
        with tempfile.TemporaryDirectory() as directory:
            pom = pathlib.Path(directory, "pom.xml")
            pom.write_text("""<project xmlns="http://maven.apache.org/POM/4.0.0"><dependencies>
                <dependency><artifactId>policy-quota</artifactId><version>${ratelimit.version}</version><type>zip</type></dependency>
                <dependency><artifactId>policy-ratelimit</artifactId><version>${ratelimit.version}</version><type>zip</type></dependency>
                <dependency><artifactId>connector-http</artifactId><version>${connector-http.version}</version></dependency>
                <!--<dependency><artifactId>old</artifactId><version>${old.version}</version><type>zip</type></dependency>-->
            </dependencies></project>""")
            self.assertEqual(dict(selection.plugins_by_property([str(pom)])), {"ratelimit.version": {"policy-quota", "policy-ratelimit"}})


if __name__ == "__main__":
    unittest.main()

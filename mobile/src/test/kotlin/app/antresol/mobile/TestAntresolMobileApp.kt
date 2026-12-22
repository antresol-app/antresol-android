package app.antresol.mobile

import app.antresol.fixtures.restartComposeDelivery
import org.robolectric.TestLifecycleApplication
import java.lang.reflect.Method

/** The application of every Robolectric test of this module: Robolectric finds it by its name. */
class TestAntresolMobileApp : AntresolMobileApp(), TestLifecycleApplication {
    override fun beforeTest(method: Method) = restartComposeDelivery()

    override fun prepareTest(test: Any) = Unit

    override fun afterTest(method: Method) = Unit
}

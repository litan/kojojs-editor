package scalafiddle.server.modules

import com.google.inject.name.Named
import com.google.inject.{AbstractModule, Provides}
import com.typesafe.config.Config
import net.ceedubs.ficus.Ficus._
import net.ceedubs.ficus.readers.ArbitraryTypeReader._
import net.ceedubs.ficus.readers.ValueReader
import net.codingwell.scalaguice.ScalaModule
import play.api.Configuration
import play.api.libs.concurrent.PekkoGuiceSupport
import play.api.libs.ws.WSClient
import play.api.mvc.{Cookie, CookieHeaderEncoding}
import play.silhouette.api.crypto._
import play.silhouette.api.services._
import play.silhouette.api.util._
import play.silhouette.api.{Environment, EventBus, Silhouette, SilhouetteProvider}
import play.silhouette.crypto.{JcaCrypter, JcaCrypterSettings, JcaSigner, JcaSignerSettings}
import play.silhouette.impl.authenticators._
import play.silhouette.impl.providers._
import play.silhouette.impl.providers.oauth2._
import play.silhouette.impl.providers.state.{CsrfStateItemHandler, CsrfStateSettings}
import play.silhouette.impl.util._

import scala.concurrent.ExecutionContext
import scalafiddle.server.Persistence
import scalafiddle.server.accounts.{AccountService, AccountSettings}
import scalafiddle.server.models.services.{UserService, UserServiceImpl}
import scalafiddle.server.utils.auth.DefaultEnv

/**
  * The Guice module which wires all Silhouette dependencies. GitHub is the only way to log in, see `AllLoginProviders`.
  */
class SilhouetteModule extends AbstractModule with ScalaModule with PekkoGuiceSupport {

  /** For the cookies' `sameSite`, which can be left out (then it is Lax), null, or a value. */
  implicit val sameSiteReader: ValueReader[Option[Option[Cookie.SameSite]]] = (config: Config, path: String) =>
    if (!config.hasPathOrNull(path)) None
    else if (config.getIsNull(path)) Some(None)
    else Some(Cookie.SameSite.parse(config.getString(path)))

  override def configure(): Unit = {
    bind[Silhouette[DefaultEnv]].to[SilhouetteProvider[DefaultEnv]]
    bind[UserService].to[UserServiceImpl]
    bind[FingerprintGenerator].toInstance(new DefaultFingerprintGenerator(false))
    bind[EventBus].toInstance(EventBus())
    bind[Clock].toInstance(Clock())
    bindActor[Persistence]("persistence")
    bind[AccountService].asEagerSingleton()
  }

  @Provides
  def provideAccountSettings(configuration: Configuration): AccountSettings = AccountSettings(configuration)

  @Provides
  def provideIDGenerator()(implicit ec: ExecutionContext): IDGenerator = new SecureRandomIDGenerator()

  @Provides
  def provideHTTPLayer(client: WSClient)(implicit ec: ExecutionContext): HTTPLayer = new PlayHTTPLayer(client)

  @Provides
  def provideEnvironment(userService: UserService,
                         authenticatorService: AuthenticatorService[CookieAuthenticator],
                         eventBus: EventBus)(implicit ec: ExecutionContext): Environment[DefaultEnv] =
    Environment[DefaultEnv](userService, authenticatorService, Seq(), eventBus)

  @Provides
  def provideSocialProviderRegistry(githubProvider: GitHubProvider): SocialProviderRegistry =
    SocialProviderRegistry(Seq(githubProvider))

  @Provides
  @Named("csrf-state-item-signer")
  def provideCSRFStateItemSigner(configuration: Configuration): Signer = signer(configuration, "csrfStateItemHandler")

  @Provides
  @Named("social-state-signer")
  def provideSocialStateSigner(configuration: Configuration): Signer = signer(configuration, "socialStateHandler")

  @Provides
  @Named("authenticator-signer")
  def provideAuthenticatorSigner(configuration: Configuration): Signer = signer(configuration, "authenticator")

  private def signer(configuration: Configuration, of: String): Signer =
    new JcaSigner(configuration.underlying.as[JcaSignerSettings](s"silhouette.$of.signer"))

  @Provides
  @Named("authenticator-crypter")
  def provideAuthenticatorCrypter(configuration: Configuration): Crypter =
    new JcaCrypter(configuration.underlying.as[JcaCrypterSettings]("silhouette.authenticator.crypter"))

  @Provides
  def provideAuthenticatorService(@Named("authenticator-signer") signer: Signer,
                                  @Named("authenticator-crypter") crypter: Crypter,
                                  cookieHeaderEncoding: CookieHeaderEncoding,
                                  fingerprintGenerator: FingerprintGenerator,
                                  idGenerator: IDGenerator,
                                  configuration: Configuration,
                                  clock: Clock)(implicit ec: ExecutionContext): AuthenticatorService[CookieAuthenticator] =
    new CookieAuthenticatorService(
      configuration.underlying.as[CookieAuthenticatorSettings]("silhouette.authenticator"),
      None,
      signer,
      cookieHeaderEncoding,
      new CrypterAuthenticatorEncoder(crypter),
      fingerprintGenerator,
      idGenerator,
      clock
    )

  @Provides
  def provideCsrfStateItemHandler(idGenerator: IDGenerator,
                                  @Named("csrf-state-item-signer") signer: Signer,
                                  configuration: Configuration)(implicit ec: ExecutionContext): CsrfStateItemHandler =
    new CsrfStateItemHandler(configuration.underlying.as[CsrfStateSettings]("silhouette.csrfStateItemHandler"), idGenerator, signer)

  @Provides
  def provideSocialStateHandler(@Named("social-state-signer") signer: Signer, csrfStateItemHandler: CsrfStateItemHandler)(
      implicit ec: ExecutionContext): SocialStateHandler =
    new DefaultSocialStateHandler(Set(csrfStateItemHandler), signer)

  @Provides
  def provideGitHubProvider(httpLayer: HTTPLayer,
                            socialStateHandler: SocialStateHandler,
                            configuration: Configuration): GitHubProvider =
    new GitHubProvider(httpLayer, socialStateHandler, configuration.underlying.as[OAuth2Settings]("silhouette.github"))
}

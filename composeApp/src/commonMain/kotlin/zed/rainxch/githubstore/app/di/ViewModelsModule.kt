package zed.rainxch.githubstore.app.di

import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import zed.rainxch.apps.presentation.AppsViewModel
import zed.rainxch.apps.presentation.import.ExternalImportViewModel
import zed.rainxch.apps.presentation.starred.StarredPickerViewModel
import zed.rainxch.auth.presentation.AuthenticationViewModel
import zed.rainxch.core.domain.model.repository.DiscoveryPlatform
import zed.rainxch.core.presentation.navigation.GithubStoreGraph
import zed.rainxch.details.presentation.DetailsViewModel
import zed.rainxch.details.presentation.about.DetailsAboutViewModel
import zed.rainxch.details.presentation.markdownviewer.MarkdownViewerViewModel
import zed.rainxch.details.presentation.whatsnew.DetailsWhatsNewViewModel
import zed.rainxch.devprofile.presentation.DeveloperProfileViewModel
import zed.rainxch.favourites.presentation.FavouritesViewModel
import zed.rainxch.favourites.presentation.import.ImportStarsViewModel
import zed.rainxch.feed.presentation.FeedViewModel
import zed.rainxch.home.presentation.HomeViewModel
import zed.rainxch.home.presentation.categorylist.CategoryListViewModel
import zed.rainxch.profile.presentation.ProfileViewModel
import zed.rainxch.profile.presentation.announcements.AnnouncementsViewModel
import zed.rainxch.profile.presentation.inbox.InboxViewModel
import zed.rainxch.profile.presentation.whatsnew.WhatsNewViewModel
import zed.rainxch.recentlyviewed.presentation.RecentlyViewedViewModel
import zed.rainxch.repopages.presentation.issuedetail.IssueDetailViewModel
import zed.rainxch.repopages.presentation.issues.IssuesViewModel
import zed.rainxch.repopages.presentation.pulls.PullsViewModel
import zed.rainxch.repopages.presentation.security.SecurityViewModel
import zed.rainxch.reviews.presentation.ReviewsViewModel
import zed.rainxch.reviews.presentation.moderation.ModerationViewModel
import zed.rainxch.search.presentation.SearchViewModel
import zed.rainxch.starred.presentation.StarredReposViewModel
import zed.rainxch.tweaks.presentation.TweaksViewModel
import zed.rainxch.tweaks.presentation.appinfo.AppInfoViewModel
import zed.rainxch.tweaks.presentation.diagnostics.DiagnosticsViewModel
import zed.rainxch.tweaks.presentation.feedback.FeedbackViewModel
import zed.rainxch.tweaks.presentation.hidden.HiddenRepositoriesViewModel
import zed.rainxch.tweaks.presentation.hosttokens.HostTokensViewModel
import zed.rainxch.tweaks.presentation.licenses.LicensesViewModel
import zed.rainxch.tweaks.presentation.mirror.MirrorPickerViewModel
import zed.rainxch.tweaks.presentation.skipped.SkippedUpdatesViewModel

val viewModelsModule =
    module {
        viewModelOf(::AppsViewModel)
        viewModelOf(::ExternalImportViewModel)
        viewModel {
            DiagnosticsViewModel(
                management = get(),
                shareManager = get(),
                tweaksRepository = get(),
            )
        }
        viewModelOf(::AuthenticationViewModel)
        viewModel { (args: GithubStoreGraph.DetailsScreen) ->
            DetailsViewModel(
                args = args,
                detailsRepository = get(),
                installer = get(),
                platform = get(),
                helper = get(),
                shareManager = get(),
                installedAppsRepository = get(),
                favouritesRepository = get(),
                starredRepository = get(),
                packageMonitor = get(),
                syncInstalledAppsUseCase = get(),
                translationRepository = get(),
                logger = get(),
                tweaksRepository = get(),
                seenReposRepository = get(),
                installationManager = get(),
                attestationVerifier = get(),
                downloadOrchestrator = get(),
                externalImportRepository = get(),
                apkInspector = get(),
                userSessionRepository = get(),
                reviewsRepository = get(),
                systemInstallSerializer = get(),
                appScope = get(),
                gatewayStatusObserver = get(),
                writeSubmissionRunner = get(),
                sceneRegistry = get(),
                installSettlementPort = get(),
                digestVerifier = get(),
            )
        }
        viewModel { (args: GithubStoreGraph.DetailsAboutScreen) ->
            DetailsAboutViewModel(
                args = args,
                detailsRepository = get(),
                translationRepository = get(),
            )
        }
        viewModel { (args: GithubStoreGraph.DetailsWhatsNewScreen) ->
            DetailsWhatsNewViewModel(
                args = args,
                detailsRepository = get(),
                translationRepository = get(),
            )
        }
        viewModelOf(::MarkdownViewerViewModel)
        viewModelOf(::DeveloperProfileViewModel)
        viewModelOf(::ModerationViewModel)
        viewModelOf(::ReviewsViewModel)
        viewModelOf(::IssuesViewModel)
        viewModel {
            IssueDetailViewModel(
                savedStateHandle = get(),
                repository = get(),
                userSessionRepository = get(),
                installedAppsRepository = getOrNull(),
                tweaksRepository = getOrNull(),
            )
        }
        viewModelOf(::SecurityViewModel)
        viewModelOf(::PullsViewModel)
        viewModelOf(::FavouritesViewModel)
        viewModelOf(::ImportStarsViewModel)
        viewModelOf(::HomeViewModel)
        viewModelOf(::FeedViewModel)
        viewModelOf(::RecentlyViewedViewModel)
        viewModel { params ->
            SearchViewModel(
                searchRepository = get(),
                installedAppsRepository = get(),
                syncInstalledAppsUseCase = get(),
                favouritesRepository = get(),
                starredRepository = get(),
                logger = get(),
                shareManager = get(),
                platform = get(),
                clipboardHelper = get(),
                tweaksRepository = get(),
                seenReposRepository = get(),
                searchHistoryRepository = get(),
                hiddenReposRepository = get(),
                userSessionRepository = get(),
                browseFilterStore = get(),
                initialPlatform = params.getOrNull<DiscoveryPlatform>(),
                gatewayStatusObserver = get(),
                sceneRegistry = get(),
                translationRepository = get(),
            )
        }
        viewModelOf(::ProfileViewModel)
        viewModelOf(::InboxViewModel)
        viewModel {
            TweaksViewModel(
                tweaksRepository = get(),
                translationModelCatalog = get(),
                externalInstallerRepository = get(),
                appVersionInfo = get(),
                installerStatusProvider = get(),
                proxyRepository = get(),
                proxyTester = get(),
                updateScheduleManager = get(),
                seenReposRepository = get(),
                logger = get(),
                aggressiveOemDetector = get(),
                cacheRepository = get(),
                diagnosticSession = get(),
                shareManager = get(),
                updateTasks = get(),
                downloadTargetResolver = getOrNull(),
                downloadArchiveExporter = getOrNull(),
                fileLocationsProvider = getOrNull(),
                mirrorRepository = getOrNull(),
                translationRepository = getOrNull(),
                diagnosticManagement = getOrNull(),
            )
        }
        viewModelOf(::FeedbackViewModel)
        viewModelOf(::StarredReposViewModel)
        viewModelOf(::StarredPickerViewModel)
        viewModelOf(::SkippedUpdatesViewModel)
        viewModelOf(::HiddenRepositoriesViewModel)
        viewModelOf(::HostTokensViewModel)
        viewModelOf(::LicensesViewModel)
        viewModelOf(::AppInfoViewModel)
        viewModelOf(::WhatsNewViewModel)
        viewModelOf(::AnnouncementsViewModel)
        viewModelOf(::CategoryListViewModel)
        viewModelOf(::MirrorPickerViewModel)
    }

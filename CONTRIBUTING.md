# Contributing

iKojo relies on individual contributions to keep it up to date. Please read through this (short) guide to make sure your
contributions can be easily integrated into the project.

## Setting up a development environment

See [README.md](README.md). You need this repository and [kojojs-core](https://github.com/litan/kojojs-core).

## Supporting new libraries

By far the most common contribution is adding support for a new library (or a version of a library). To do this you simply need to edit the `libraries.json`
file under the `editor` project (server/src/main/resources/libraries.json).

Although the editor (and router) automatically reload library information, because it's packaged inside resources you'll need to restart the editor (and router)
to be able to use the new libraries. Press `Enter` to stop the editor and start it again with `run`. The router you can simply restart with `router/reStart`
and there is no need to restart the compiler server as it will automatically reconnect to the router.

Please follow these rules for adding a new library:

1. Never remove old versions of libraries
1. When adding a new version, make it the first in the list of versions
1. A new library should be added under an appropriate group. If no group seems to match, contact the maintainers.
1. Remember to fill in all fields, including the doc link (which can be a Github project name or a full URL)
1. Test the newly added library in your local editor, using the library and its features.

When everything works locally, you can submit a PR with your changes to the main repo.

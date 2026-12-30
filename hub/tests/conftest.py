"""Cada prueba empieza sin catálogos de apps vistos: esa memoria vive en el módulo (hay un solo hub por proceso)."""
import pytest

from aurora import app_links


@pytest.fixture(autouse=True)
def _sin_catalogos_vistos():
    app_links._CONOCIDAS.clear()
    yield

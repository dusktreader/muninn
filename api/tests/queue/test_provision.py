from unittest.mock import AsyncMock, Mock

from anyio import run
import pytest
from nats.js.errors import BucketNotFoundError, NotFoundError

from muninn.queue.constants import NatsSubject
from muninn.queue.provision import (
    STREAM_NAMES,
    connect_with_retry,
    ensure_object_store,
    ensure_stream,
    remove_legacy_streams,
    stream_config,
)


@pytest.mark.unit
def test_stream_configs_use_stable_names_and_subjects() -> None:
    assert STREAM_NAMES == {
        NatsSubject.JOBS: "MUNINN_JOBS",
        NatsSubject.COMPLETIONS: "MUNINN_JOB_COMPLETIONS",
        NatsSubject.DEAD_LETTERS: "MUNINN_DEAD_LETTER",
    }
    for subject in NatsSubject:
        config = stream_config(subject)
        assert config.name == STREAM_NAMES[subject]
        assert config.subjects == [subject.value]


@pytest.mark.unit
def test_legacy_wildcard_stream_is_removed_before_reconciliation() -> None:
    run(_test_legacy_wildcard_stream_is_removed_before_reconciliation)


async def _test_legacy_wildcard_stream_is_removed_before_reconciliation() -> None:
    js = AsyncMock()
    stream = Mock()
    stream.config.name = "MUNINN"
    js.streams_info.return_value = [stream]

    await remove_legacy_streams(js)

    js.delete_stream.assert_awaited_once_with("MUNINN")


@pytest.mark.unit
def test_missing_stream_is_created() -> None:
    run(_test_missing_stream_is_created)


async def _test_missing_stream_is_created() -> None:
    js = AsyncMock()
    js.stream_info.side_effect = NotFoundError(description="missing")
    await ensure_stream(js, NatsSubject.JOBS)
    js.add_stream.assert_awaited_once()
    assert js.add_stream.await_args.args[0].name == "MUNINN_JOBS"
    assert js.add_stream.await_args.args[0].subjects == ["muninn.jobs"]


@pytest.mark.unit
def test_existing_object_store_is_left_in_place() -> None:
    run(_test_existing_object_store_is_left_in_place)


async def _test_existing_object_store_is_left_in_place() -> None:
    js = AsyncMock()
    await ensure_object_store(js, "muninn")
    js.create_object_store.assert_not_awaited()


@pytest.mark.unit
def test_missing_object_store_is_created() -> None:
    run(_test_missing_object_store_is_created)


async def _test_missing_object_store_is_created() -> None:
    js = AsyncMock()
    js.object_store.side_effect = BucketNotFoundError(description="missing")
    await ensure_object_store(js, "muninn")
    js.create_object_store.assert_awaited_once_with(bucket="muninn")


@pytest.mark.unit
def test_connect_with_retry_retries_until_nats_is_available(monkeypatch: pytest.MonkeyPatch) -> None:
    run(_test_connect_with_retry_retries_until_nats_is_available, monkeypatch)


async def _test_connect_with_retry_retries_until_nats_is_available(monkeypatch: pytest.MonkeyPatch) -> None:
    client = Mock()
    client.connect = AsyncMock(side_effect=[RuntimeError("not ready"), None])
    monkeypatch.setattr("muninn.queue.provision.NATS", Mock(return_value=client))
    monkeypatch.setattr("muninn.queue.provision.CONNECT_RETRY_INTERVAL_SECONDS", 0)
    await connect_with_retry("nats://muninn-nats:4222")
    assert client.connect.await_count == 2

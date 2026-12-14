package org.metricshub.ssh;

import com.trilead.ssh2.ChannelCondition;
import com.trilead.ssh2.Connection;
import com.trilead.ssh2.InteractiveCallback;
import com.trilead.ssh2.SFTPException;
import com.trilead.ssh2.SFTPv3Client;
import com.trilead.ssh2.SFTPv3DirectoryEntry;
import com.trilead.ssh2.SFTPv3FileAttributes;
import com.trilead.ssh2.SFTPv3FileHandle;
import com.trilead.ssh2.Session;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

class SSHClientTest {

	private static final String HOSTNAME = "host";
	private static final String TEXT = "Hello World";
	private static final String USERNAME = "user";
	private static final String PASSWORD = "pass";

	@Test
	void testTransferBytesCopy() throws Exception {
		try (
			final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()
		) {
			Assertions.assertEquals(1, SshClient.transferBytes(byteArrayInputStream, byteArrayOutputStream, 1));
			Assertions.assertEquals("H", byteArrayOutputStream.toString());

			Assertions.assertEquals(2, SshClient.transferBytes(byteArrayInputStream, byteArrayOutputStream, 2));
			Assertions.assertEquals("Hel", byteArrayOutputStream.toString());

			Assertions.assertEquals(3, SshClient.transferBytes(byteArrayInputStream, byteArrayOutputStream, 3));
			Assertions.assertEquals("Hello ", byteArrayOutputStream.toString());

			Assertions.assertEquals(5, SshClient.transferBytes(byteArrayInputStream, byteArrayOutputStream, 10));
			Assertions.assertEquals(TEXT, byteArrayOutputStream.toString());
		}

		try (
			final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()
		) {
			Assertions.assertEquals(TEXT.length(), SshClient.transferBytes(byteArrayInputStream, byteArrayOutputStream, 0));
			Assertions.assertEquals(TEXT, byteArrayOutputStream.toString());
		}

		try (
			final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()
		) {
			Assertions.assertEquals(TEXT.length(), SshClient.transferBytes(byteArrayInputStream, byteArrayOutputStream, -1));
			Assertions.assertEquals(TEXT, byteArrayOutputStream.toString());
		}
	}

	@Test
	void testTransferAllBytes() throws Exception {
		try (
			final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()
		) {
			Assertions.assertEquals(TEXT.length(), SshClient.transferAllBytes(byteArrayInputStream, byteArrayOutputStream));
			Assertions.assertEquals(TEXT, byteArrayOutputStream.toString());
		}
	}

	@Test
	void testCheckIfConnected() {
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.checkIfConnected());

			Mockito.doReturn(Mockito.mock(Connection.class)).when(sshClient).getSshConnection();
			sshClient.checkIfConnected();
		}
	}

	@Test
	void testCheckIfAuthenticated() {
		final Connection sshConnection = Mockito.mock(Connection.class);

		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(false).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.checkIfAuthenticated());

			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();
			sshClient.checkIfAuthenticated();
		}
	}

	@Test
	void testCheckIfSessionOpened() {
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.checkIfSessionOpened());

			Mockito.doReturn(Mockito.mock(Session.class)).when(sshClient).getSshSession();
			sshClient.checkIfSessionOpened();
		}
	}

	@Test
	void testHasTimeoutSession() {
		Assertions.assertFalse(
			SshClient.hasTimeoutSession(ChannelCondition.STDOUT_DATA | ChannelCondition.EOF | ChannelCondition.CLOSED)
		);
		Assertions.assertTrue(SshClient.hasTimeoutSession(ChannelCondition.STDOUT_DATA | ChannelCondition.TIMEOUT));
	}

	@Test
	void testHasEndOfFileSession() {
		Assertions.assertFalse(
			SshClient.hasEndOfFileSession(ChannelCondition.STDOUT_DATA | ChannelCondition.TIMEOUT | ChannelCondition.CLOSED)
		);
		Assertions.assertTrue(SshClient.hasEndOfFileSession(ChannelCondition.STDOUT_DATA | ChannelCondition.EOF));
	}

	@Test
	void testHasSessionClosed() {
		Assertions.assertFalse(
			SshClient.hasSessionClosed(ChannelCondition.STDOUT_DATA | ChannelCondition.TIMEOUT | ChannelCondition.EOF)
		);
		Assertions.assertTrue(SshClient.hasSessionClosed(ChannelCondition.STDOUT_DATA | ChannelCondition.CLOSED));
	}

	@Test
	void testHasStdoutData() {
		Assertions.assertFalse(
			SshClient.hasStdoutData(ChannelCondition.STDERR_DATA | ChannelCondition.TIMEOUT | ChannelCondition.EOF)
		);
		Assertions.assertTrue(SshClient.hasStdoutData(ChannelCondition.STDOUT_DATA | ChannelCondition.CLOSED));
	}

	@Test
	void testHasStderrData() {
		Assertions.assertFalse(
			SshClient.hasStderrData(ChannelCondition.STDOUT_DATA | ChannelCondition.TIMEOUT | ChannelCondition.EOF)
		);
		Assertions.assertTrue(SshClient.hasStderrData(ChannelCondition.STDERR_DATA | ChannelCondition.CLOSED));
	}

	@Test
	void testOpenSession() throws Exception {
		final Connection sshConnection = Mockito.mock(Connection.class);
		final Session sshSession = Mockito.mock(Session.class);

		// Case not Connected
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.openSession());
		}

		// Case not authenticate
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(false).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.openSession());
		}

		// Case OK
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();
			Mockito.doReturn(sshSession).when(sshConnection).openSession();

			sshClient.openSession();

			Assertions.assertEquals(sshSession, sshClient.getSshSession());
		}
	}

	@Test
	void testOpenTerminal() throws Exception {
		final Connection sshConnection = Mockito.mock(Connection.class);
		final Session sshSession = Mockito.mock(Session.class);

		// Case not Connected
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();
			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.openTerminal());
		}

		// Case not authenticate
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(false).when(sshConnection).isAuthenticationComplete();

			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.openTerminal());
		}

		// case Session not opened
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.openTerminal());
		}

		// Case OK
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();
			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doNothing().when(sshSession).requestPTY("dumb", 10000, 24, 640, 480, new byte[] { 53, 0, 0, 0, 0, 0 });
			Mockito.doNothing().when(sshSession).startShell();

			sshClient.openTerminal();
		}
	}

	@Test
	void testWrite() throws Exception {
		final Connection sshConnection = Mockito.mock(Connection.class);
		final Session sshSession = Mockito.mock(Session.class);

		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfConnected();
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();
			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();

			sshClient.write(null);
		}

		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfConnected();
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();
			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();

			sshClient.write("");
		}

		// Case not Connected
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();
			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.write(TEXT));
		}

		// Case not authenticate
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(false).when(sshConnection).isAuthenticationComplete();

			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.write(TEXT));
		}

		// case Session not opened
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.write(TEXT));
		}

		// case charset = null
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME, (Charset) null))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.write(TEXT));
		}

		// case stdin = null
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.write(TEXT));
		}

		// case OK
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream()
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(byteArrayOutputStream).when(sshSession).getStdin();

			sshClient.write(TEXT);

			Assertions.assertEquals(TEXT, byteArrayOutputStream.toString());
		}
	}

	@Test
	void testRead() throws Exception {
		final Connection sshConnection = Mockito.mock(Connection.class);
		final Session sshSession = Mockito.mock(Session.class);

		// case timeout 0 or negative
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Assertions.assertThrows(IllegalArgumentException.class, () -> sshClient.read(1, 0));
			Assertions.assertThrows(IllegalArgumentException.class, () -> sshClient.read(1, -1));
		}

		// Case not Connected
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();
			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.read(1, 5));
		}

		// Case not authenticate
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(false).when(sshConnection).isAuthenticationComplete();

			Mockito.verify(sshClient, Mockito.never()).checkIfSessionOpened();
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.read(1, 5));
		}

		// case Session not opened
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.read(1, 5));
		}

		// case charset = null
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME, (Charset) null))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.read(1, 5));
		}

		// case stdout = null
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.read(1, 5));
		}

		// case stderr = null
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.read(1, 5));
		}

		// case timeout
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.TIMEOUT).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.empty(), sshClient.read(1, 5));
		}

		// case session closed
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.CLOSED).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.empty(), sshClient.read(1, 5));
		}

		// case EOF
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.EOF).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.empty(), sshClient.read(1, 5));
		}

		// case read 1 byte from Stout
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.STDOUT_DATA).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.of("H"), sshClient.read(1, 5));
		}

		// case read 1 byte from Stderr
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream("".getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("Err".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.STDERR_DATA).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.of("E"), sshClient.read(1, 5));
		}

		// case read Stdout + 3 bytes from Stderr
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("Error".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito
				.doReturn(ChannelCondition.STDOUT_DATA | ChannelCondition.STDERR_DATA)
				.when(sshClient)
				.waitForNewData(5000L);

			Assertions.assertEquals(Optional.of("Hello WorldErr"), sshClient.read(TEXT.length() + 3, 5));
		}

		// case read all only Stdout
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.STDOUT_DATA | ChannelCondition.EOF).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.of(TEXT), sshClient.read(0, 5));
		}

		// case read all only Stderr
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream("".getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("Error".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito.doReturn(ChannelCondition.STDERR_DATA | ChannelCondition.CLOSED).when(sshClient).waitForNewData(5000L);

			Assertions.assertEquals(Optional.of("Error"), sshClient.read(0, 5));
		}

		// case read All Stdout and Stderr
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final ByteArrayInputStream stdout = new ByteArrayInputStream(TEXT.getBytes());
			final ByteArrayInputStream stderr = new ByteArrayInputStream("Error".getBytes())
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Mockito.doReturn(sshSession).when(sshClient).getSshSession();
			Mockito.doReturn(stdout).when(sshSession).getStdout();
			Mockito.doReturn(stderr).when(sshSession).getStderr();
			Mockito
				.doReturn(ChannelCondition.STDOUT_DATA | ChannelCondition.STDERR_DATA)
				.when(sshClient)
				.waitForNewData(5000L);

			Assertions.assertEquals(Optional.of("Hello WorldError"), sshClient.read(0, 5));
		}
	}

	@Test
	void testFileSize() throws Exception {
		final Connection sshConnection = Mockito.mock(Connection.class);
		final String filePath = "/path/to/file.txt";

		// Case not Connected
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.verify(sshClient, Mockito.never()).checkIfAuthenticated();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.fileSize(filePath));
		}

		// Case not authenticated
		try (final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME))) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(false).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.fileSize(filePath));
		}

		// Case file does not exist (IOException)
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					Mockito.when(mock.stat(filePath)).thenThrow(new IOException("File not found"));
				}
			)
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertThrows(IOException.class, () -> sshClient.fileSize(filePath));
		}

		// Case file size is 0
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					final SFTPv3FileAttributes attributes = new SFTPv3FileAttributes();
					attributes.size = 0L;
					Mockito.when(mock.stat(filePath)).thenReturn(attributes);
				}
			)
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertEquals(0L, sshClient.fileSize(filePath));
		}

		// Case file size is small (100 bytes)
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					final SFTPv3FileAttributes attributes = new SFTPv3FileAttributes();
					attributes.size = 100L;
					Mockito.when(mock.stat(filePath)).thenReturn(attributes);
				}
			)
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertEquals(100L, sshClient.fileSize(filePath));
		}

		// Case file size is large (1GB)
		try (
			final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME));
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					final SFTPv3FileAttributes attributes = new SFTPv3FileAttributes();
					attributes.size = 1073741824L;
					Mockito.when(mock.stat(filePath)).thenReturn(attributes);
				}
			)
		) {
			Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
			Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();

			Assertions.assertEquals(1073741824L, sshClient.fileSize(filePath));
		}
	}

	private static final int REGULAR_FILE = 0100644;
	private static final int DIRECTORY = 0040755;
	private static final int SYMBOLIC_LINK = 0120777;
	private static final int CHARACTER_DEVICE = 0020666;
	private static final int BLOCK_DEVICE = 0060660;
	private static final int SOCKET = 0140755;

	private static SFTPv3FileAttributes attributes(final int permissions, final long size, final long mtime) {
		final SFTPv3FileAttributes attributes = new SFTPv3FileAttributes();
		attributes.permissions = permissions;
		attributes.size = size;
		attributes.mtime = mtime;
		attributes.atime = mtime + 1;
		return attributes;
	}

	private static SFTPv3DirectoryEntry entry(final String filename, final int permissions) {
		return entry(filename, permissions, 0, 0);
	}

	private static SFTPv3DirectoryEntry entry(
		final String filename,
		final int permissions,
		final long size,
		final long mtime
	) {
		final SFTPv3DirectoryEntry entry = new SFTPv3DirectoryEntry();
		entry.filename = filename;
		entry.attributes = attributes(permissions, size, mtime);
		return entry;
	}

	private static SshClient authenticatedClient() {
		return authenticatedClient(StandardCharsets.UTF_8);
	}

	private static SshClient authenticatedClient(final Charset charset) {
		final Connection sshConnection = Mockito.mock(Connection.class);
		Mockito.doReturn(true).when(sshConnection).isAuthenticationComplete();
		final SshClient sshClient = Mockito.spy(new SshClient(HOSTNAME, charset));
		Mockito.doReturn(sshConnection).when(sshClient).getSshConnection();
		return sshClient;
	}

	private static SFTPException sftpException(final int code) throws Exception {
		// The constructor is package-private
		final Constructor<SFTPException> constructor = SFTPException.class.getDeclaredConstructor(String.class, int.class);
		constructor.setAccessible(true);
		return constructor.newInstance("SFTP error", code);
	}

	private static SFTPException noSuchFile() throws Exception {
		// The server reports SSH_FX_NO_SUCH_FILE (2)
		return sftpException(2);
	}

	/**
	 * Stubs a remote file: openFileRO returns a handle whose fstat reports the specified size, and read serves the
	 * content (which may be shorter than the size, like a file that shrank since it was opened).
	 */
	private static SFTPv3FileHandle stubFile(
		final SFTPv3Client mock,
		final String path,
		final byte[] content,
		final long size
	) throws IOException {
		final SFTPv3FileHandle handle = Mockito.mock(SFTPv3FileHandle.class);
		Mockito.when(mock.openFileRO(path)).thenReturn(handle);
		final SFTPv3FileAttributes attributes = new SFTPv3FileAttributes();
		attributes.size = size;
		Mockito.when(mock.fstat(handle)).thenReturn(attributes);
		Mockito
			.when(
				mock.read(Mockito.eq(handle), Mockito.anyLong(), Mockito.any(byte[].class), Mockito.anyInt(), Mockito.anyInt())
			)
			.thenAnswer(invocation -> {
				final long offset = invocation.getArgument(1);
				final byte[] destination = invocation.getArgument(2);
				final int destinationOffset = invocation.getArgument(3);
				final int length = invocation.getArgument(4);
				// Like sshlib
				if (length > 32768 || length <= 0) {
					throw new IllegalArgumentException("invalid len argument");
				}
				if (offset >= content.length) {
					return -1;
				}
				final int count = (int) Math.min(length, content.length - offset);
				System.arraycopy(content, (int) offset, destination, destinationOffset, count);
				return count;
			});
		return handle;
	}

	private static byte[] content(final int size) {
		final byte[] content = new byte[size];
		for (int i = 0; i < size; i++) {
			content[i] = (byte) (i % 251);
		}
		return content;
	}

	@Test
	void testReadBytes() throws Exception {
		final byte[] content = content(100_000);
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					stubFile(mock, "/var/log/app.log", content, content.length);
					stubFile(mock, "/var/log/shrunk.log", content(150), 200);
					Mockito.when(mock.openFileRO("/missing")).thenThrow(noSuchFile());
					Mockito.when(mock.openFileRO("/denied")).thenThrow(sftpException(3));
					final SFTPv3FileHandle broken = stubFile(mock, "/broken", content, content.length);
					Mockito
						.doThrow(new IOException("Connection lost"))
						.when(mock)
						.read(Mockito.eq(broken), Mockito.anyLong(), Mockito.any(), Mockito.anyInt(), Mockito.anyInt());
					final SFTPv3FileHandle directory = stubFile(mock, "/var/log", content, content.length);
					Mockito.when(mock.fstat(directory)).thenReturn(attributes(DIRECTORY, content.length, 0));
					final SFTPv3FileHandle procfs = stubFile(mock, "/proc/meminfo", content, 0);
					Mockito.when(mock.fstat(procfs)).thenReturn(attributes(REGULAR_FILE, 0, 0));
				}
			);
			final SshClient sshClient = authenticatedClient()
		) {
			// The whole file, in 32 KiB requests (32768 * 3 + 1696)
			SshClient.ReadResult result = sshClient.readBytes("/var/log/app.log", 0, 100_000);
			Assertions.assertArrayEquals(content, result.bytes);
			Assertions.assertEquals(100_000, result.size);
			final SFTPv3Client sftpClient = mockedConstruction.constructed().get(0);
			Mockito
				.verify(sftpClient, Mockito.times(3))
				.read(Mockito.any(), Mockito.anyLong(), Mockito.any(), Mockito.anyInt(), Mockito.eq(32768));
			Mockito
				.verify(sftpClient, Mockito.times(1))
				.read(Mockito.any(), Mockito.eq(98304L), Mockito.any(), Mockito.eq(98304), Mockito.eq(1696));

			// From an offset, fewer bytes at the end of the file
			result = sshClient.readBytes("/var/log/app.log", 99_990, 50);
			Assertions.assertArrayEquals(Arrays.copyOfRange(content, 99_990, 100_000), result.bytes);
			Assertions.assertEquals(100_000, result.size);

			// A range in the middle
			result = sshClient.readBytes("/var/log/app.log", 10, 5);
			Assertions.assertArrayEquals(Arrays.copyOfRange(content, 10, 15), result.bytes);

			// Nothing at or beyond the size, nor for a zero length
			Assertions.assertEquals(0, sshClient.readBytes("/var/log/app.log", 100_000, 10).bytes.length);
			Assertions.assertEquals(0, sshClient.readBytes("/var/log/app.log", 200_000, 10).bytes.length);
			Assertions.assertEquals(0, sshClient.readBytes("/var/log/app.log", 0, 0).bytes.length);

			// A negative offset or length is a caller bug, not an empty read
			Assertions.assertThrows(IllegalArgumentException.class, () -> sshClient.readBytes("/var/log/app.log", -5, 10));
			Assertions.assertThrows(IllegalArgumentException.class, () -> sshClient.readBytes("/var/log/app.log", 0, -1));

			// A file that shrank since it was opened: what is left, and the size at open
			result = sshClient.readBytes("/var/log/shrunk.log", 0, 1000);
			Assertions.assertArrayEquals(content(150), result.bytes);
			Assertions.assertEquals(200, result.size);

			// A missing file is a NoSuchFileException, other SFTP errors surface as is
			final NoSuchFileException notFound = Assertions.assertThrows(
				NoSuchFileException.class,
				() -> sshClient.readBytes("/missing", 0, 10)
			);
			Assertions.assertEquals("/missing", notFound.getFile());
			Assertions.assertTrue(notFound.getCause() instanceof SFTPException);
			final SFTPException denied = Assertions.assertThrows(
				SFTPException.class,
				() -> sshClient.readBytes("/denied", 0, 10)
			);
			Assertions.assertEquals(3, denied.getServerErrorCode());

			// The handle is closed after every read, failed ones included
			Assertions.assertThrows(IOException.class, () -> sshClient.readBytes("/broken", 0, 10));

			// A directory is not read, even when the server opens it
			final IOException directory = Assertions.assertThrows(
				IOException.class,
				() -> sshClient.readBytes("/var/log", 0, 10)
			);
			Assertions.assertEquals("/var/log is a directory", directory.getMessage());

			// procfs reports a size of 0 for files that have data: read until the end or the length
			result = sshClient.readBytes("/proc/meminfo", 0, 200_000);
			Assertions.assertArrayEquals(content, result.bytes);
			Assertions.assertEquals(0, result.size);
			result = sshClient.readBytes("/proc/meminfo", 40_000, 5);
			Assertions.assertArrayEquals(Arrays.copyOfRange(content, 40_000, 40_005), result.bytes);
			Mockito.verify(sftpClient, Mockito.times(11)).closeFile(Mockito.any());

			// One SFTP client for all of them
			Assertions.assertEquals(1, mockedConstruction.constructed().size());
		}

		// Not authenticated
		try (final SshClient sshClient = new SshClient(HOSTNAME)) {
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.readBytes("/var/log/app.log", 0, 10));
		}
	}

	@Test
	void testReadFile() throws Exception {
		final byte[] latin1 = "café\nthé\n".getBytes(StandardCharsets.ISO_8859_1);
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					stubFile(mock, "/latin1.txt", latin1, latin1.length);
					stubFile(mock, "/huge.log", content(100), 3L << 30);
					stubFile(mock, "/2gib.log", content(100), Integer.MAX_VALUE);
					Mockito.when(mock.openFileRO("/missing")).thenThrow(noSuchFile());
				}
			);
			final SshClient sshClient = authenticatedClient(StandardCharsets.ISO_8859_1)
		) {
			// Decoded with the charset of the client
			Assertions.assertEquals("café\nthé\n", sshClient.readFile("/latin1.txt", null, null));
			Assertions.assertEquals("thé", sshClient.readFile("/latin1.txt", 5L, 3));
			Assertions.assertEquals("thé\n", sshClient.readFile("/latin1.txt", 5L, null));
			Assertions.assertEquals("", sshClient.readFile("/latin1.txt", 50L, null));

			// More than 2 GiB to read is an error, not an empty string; a bounded read of a huge file works
			Assertions.assertThrows(IOException.class, () -> sshClient.readFile("/huge.log", null, null));
			Assertions.assertEquals(10, sshClient.readFile("/huge.log", 0L, 10).length());
			// Just below 2 GiB, beyond the largest array the JVM allocates: an IOException, not an OutOfMemoryError
			Assertions.assertThrows(IOException.class, () -> sshClient.readFile("/2gib.log", null, null));

			Assertions.assertThrows(NoSuchFileException.class, () -> sshClient.readFile("/missing", null, null));

			final SFTPv3Client sftpClient = mockedConstruction.constructed().get(0);
			Mockito.verify(sftpClient, Mockito.times(7)).closeFile(Mockito.any());
			Assertions.assertEquals(1, mockedConstruction.constructed().size());
		}

		// No charset
		try (final SshClient sshClient = authenticatedClient(null)) {
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.readFile("/latin1.txt", null, null));
		}
	}

	@Test
	void testSftpClientSharedUntilClose() throws Exception {
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					final SFTPv3FileAttributes attributes = attributes(REGULAR_FILE, 10, 100);
					attributes.uid = 0;
					attributes.gid = 0;
					Mockito.when(mock.stat("/file")).thenReturn(attributes);
					Mockito.when(mock.canonicalPath("/file")).thenReturn("/file");
					stubFile(mock, "/file", content(10), 10);
				}
			)
		) {
			final SshClient sshClient = authenticatedClient();

			// Opened on first use only
			Assertions.assertEquals(0, mockedConstruction.constructed().size());

			Assertions.assertEquals(10, sshClient.fileSize("/file"));
			Assertions.assertEquals("100\t101\t-\t644\t10\t-\tFILE\t0\t0\t/file", sshClient.readFileAttributes("/file"));
			Assertions.assertEquals(10, sshClient.readBytes("/file", 0, 100).bytes.length);
			Assertions.assertEquals(10, sshClient.readFile("/file", null, null).length());
			sshClient.listFiles("/", null, 1);
			sshClient.listSubdirectories("/", null);
			sshClient.removeFile("/file");

			Assertions.assertEquals(1, mockedConstruction.constructed().size());
			final SFTPv3Client sftpClient = mockedConstruction.constructed().get(0);
			Mockito.verify(sftpClient).rm("/file");
			Mockito.verify(sftpClient, Mockito.never()).close();

			// The deprecated disconnect() closes it too, once
			sshClient.disconnect();
			sshClient.close();
			Mockito.verify(sftpClient, Mockito.times(1)).close();
		}
	}

	@Test
	void testFileEntry() {
		final SshClient.FileEntry legacy = new SshClient.FileEntry("/a", 1, 2);
		Assertions.assertEquals(0, legacy.atime);
		Assertions.assertEquals(-1, legacy.permissions);

		final SshClient.FileEntry entry = new SshClient.FileEntry("/a", 1, 2, 3, REGULAR_FILE);
		Assertions.assertEquals("/a", entry.path);
		Assertions.assertEquals(1, entry.size);
		Assertions.assertEquals(2, entry.mtime);
		Assertions.assertEquals(3, entry.atime);
		Assertions.assertEquals(REGULAR_FILE, entry.permissions);
	}

	private static List<String> paths(final List<SshClient.FileEntry> entries) {
		final List<String> paths = new ArrayList<>();
		for (SshClient.FileEntry entry : entries) {
			paths.add(entry.path);
		}
		return paths;
	}

	@Test
	void testListFiles() throws Exception {
		final SFTPException noSuchFile = noSuchFile();
		final List<SFTPv3DirectoryEntry> logs = Arrays.asList(
			entry(".", DIRECTORY),
			entry("..", DIRECTORY),
			entry("app.log", REGULAR_FILE, 100, 1000),
			entry(" my app;1.LOG ", REGULAR_FILE, 200, 2000),
			entry("link.log", SYMBOLIC_LINK),
			entry("dangling.log", SYMBOLIC_LINK),
			entry("dirlink.log", SYMBOLIC_LINK),
			entry("unrelated.lnk", SYMBOLIC_LINK),
			entry("tty.log", CHARACTER_DEVICE),
			entry("disk.log", BLOCK_DEVICE),
			entry("socket.log", SOCKET),
			entry("notes.txt", REGULAR_FILE, 50, 500),
			entry("sub", DIRECTORY)
		);

		// Directory with a trailing slash, no subfolders
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					Mockito.when(mock.ls("/logs/")).thenReturn(logs);
					Mockito.when(mock.stat("/logs/link.log")).thenReturn(attributes(REGULAR_FILE, 300, 3000));
					Mockito.when(mock.stat("/logs/dangling.log")).thenThrow(noSuchFile);
					Mockito.when(mock.stat("/logs/dirlink.log")).thenReturn(attributes(DIRECTORY, 0, 0));
				}
			)
		) {
			// Case-insensitive mask matched with find(); names are kept verbatim (spaces, semicolon)
			final List<SshClient.FileEntry> entries = authenticatedClient().listFiles("/logs/", "\\.log", false);

			Assertions.assertEquals(Arrays.asList("/logs/app.log", "/logs/ my app;1.LOG ", "/logs/link.log"), paths(entries));
			Assertions.assertEquals(100, entries.get(0).size);
			Assertions.assertEquals(1000, entries.get(0).mtime);
			Assertions.assertEquals(1001, entries.get(0).atime);
			Assertions.assertEquals(REGULAR_FILE, entries.get(0).permissions);
			Assertions.assertEquals(200, entries.get(1).size);
			// A symbolic link carries the attributes of its target
			Assertions.assertEquals(300, entries.get(2).size);
			Assertions.assertEquals(3000, entries.get(2).mtime);
			Assertions.assertEquals(3001, entries.get(2).atime);
			Assertions.assertEquals(REGULAR_FILE, entries.get(2).permissions);

			final SFTPv3Client sftpClient = mockedConstruction.constructed().get(0);
			// A link whose name does not match is never followed, a subfolder is not listed
			Mockito.verify(sftpClient, Mockito.never()).stat("/logs/unrelated.lnk");
			Mockito.verify(sftpClient, Mockito.never()).ls("/logs/sub");
		}

		// Subfolders, no mask
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					Mockito
						.when(mock.ls("/"))
						.thenReturn(
							Arrays.asList(
								entry(".", DIRECTORY),
								entry("..", DIRECTORY),
								entry("top.txt", REGULAR_FILE, 1, 10),
								entry("sub", DIRECTORY),
								entry("private", DIRECTORY),
								entry("sublink", SYMBOLIC_LINK)
							)
						);
					Mockito
						.when(mock.ls("/sub"))
						.thenReturn(Arrays.asList(entry("nested.log", REGULAR_FILE, 2, 20), entry("deeper", DIRECTORY)));
					Mockito.when(mock.ls("/sub/deeper")).thenReturn(Arrays.asList(entry("deep.log", REGULAR_FILE, 3, 30)));
					// An unreadable subdirectory has no file, the others keep theirs
					Mockito.when(mock.ls("/private")).thenThrow(sftpException(3));
					Mockito.when(mock.stat("/sublink")).thenReturn(attributes(DIRECTORY, 0, 0));
				}
			)
		) {
			final SshClient sshClient = authenticatedClient();
			Assertions.assertEquals(
				Arrays.asList("/top.txt", "/sub/nested.log", "/sub/deeper/deep.log"),
				paths(sshClient.listFiles("/", null, true))
			);
			final SFTPv3Client sftpClient = mockedConstruction.constructed().get(0);
			// Neither "." nor ".." nor a symbolic link to a directory is descended into
			Mockito.verify(sftpClient, Mockito.never()).ls("/.");
			Mockito.verify(sftpClient, Mockito.never()).ls("/..");
			Mockito.verify(sftpClient, Mockito.never()).ls("/sublink");

			// maxDepth: 1 lists only the directory itself, 2 adds one level, below 1 behaves as 1
			Assertions.assertEquals(Arrays.asList("/top.txt"), paths(sshClient.listFiles("/", null, 1)));
			Assertions.assertEquals(Arrays.asList("/top.txt"), paths(sshClient.listFiles("/", null, 0)));
			Assertions.assertEquals(Arrays.asList("/top.txt", "/sub/nested.log"), paths(sshClient.listFiles("/", null, 2)));
			Mockito.verify(sftpClient, Mockito.times(1)).ls("/sub/deeper");

			// The same SFTP client served every listing
			Assertions.assertEquals(1, mockedConstruction.constructed().size());
		}

		// A failed listing keeps the SFTP client for the next call; close() closes it
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> Mockito.when(mock.ls("/missing")).thenThrow(noSuchFile)
			)
		) {
			final SshClient sshClient = authenticatedClient();
			Assertions.assertThrows(SFTPException.class, () -> sshClient.listFiles("/missing", null, false));
			Assertions.assertEquals(Collections.emptyList(), sshClient.listFiles("/empty", null, false));
			Assertions.assertEquals(1, mockedConstruction.constructed().size());
			final SFTPv3Client sftpClient = mockedConstruction.constructed().get(0);
			Mockito.verify(sftpClient, Mockito.never()).close();
			sshClient.close();
			Mockito.verify(sftpClient).close();
		}

		// The server leaves out attributes: no size or no mtime skips the entry, no atime is 0
		final SFTPv3DirectoryEntry noSize = entry("nosize.log", REGULAR_FILE, 1, 10);
		noSize.attributes.size = null;
		final SFTPv3DirectoryEntry noTimes = entry("notimes.log", REGULAR_FILE, 2, 20);
		noTimes.attributes.mtime = null;
		noTimes.attributes.atime = null;
		final SFTPv3DirectoryEntry noAtime = entry("noatime.log", REGULAR_FILE, 3, 30);
		noAtime.attributes.atime = null;
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> Mockito.when(mock.ls("/partial")).thenReturn(Arrays.asList(noSize, noTimes, noAtime))
			)
		) {
			final List<SshClient.FileEntry> entries = authenticatedClient().listFiles("/partial", null, 1);
			Assertions.assertEquals(Arrays.asList("/partial/noatime.log"), paths(entries));
			Assertions.assertEquals(3, entries.get(0).size);
			Assertions.assertEquals(30, entries.get(0).mtime);
			Assertions.assertEquals(0, entries.get(0).atime);
		}

		// Not authenticated
		try (final SshClient sshClient = new SshClient(HOSTNAME)) {
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.listFiles("/logs", null, false));
		}
	}

	@Test
	void testListSubdirectories() throws Exception {
		final SFTPException noSuchFile = noSuchFile();
		final List<SFTPv3DirectoryEntry> opt = Arrays.asList(
			entry(".", DIRECTORY),
			entry("..", DIRECTORY),
			entry("node1", DIRECTORY),
			entry("Node2", DIRECTORY),
			entry("node3", SYMBOLIC_LINK),
			entry("node5", REGULAR_FILE),
			entry("other", DIRECTORY),
			entry("otherlink", SYMBOLIC_LINK)
		);

		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> {
					Mockito.when(mock.ls("/opt")).thenReturn(opt);
					Mockito.when(mock.ls("/")).thenReturn(opt);
					Mockito.when(mock.stat(Mockito.anyString())).thenReturn(attributes(DIRECTORY, 0, 0));
				}
			)
		) {
			final SshClient sshClient = authenticatedClient();

			// Case-insensitive mask; a symbolic link to a directory is not listed, nor followed
			Assertions.assertEquals(Arrays.asList("/opt/node1", "/opt/Node2"), sshClient.listSubdirectories("/opt", "^node"));

			// No mask, root directory
			Assertions.assertEquals(Arrays.asList("/node1", "/Node2", "/other"), sshClient.listSubdirectories("/", ""));
			Mockito.verify(mockedConstruction.constructed().get(0), Mockito.never()).stat(Mockito.anyString());

			// Both listings went through the same SFTP client
			Assertions.assertEquals(1, mockedConstruction.constructed().size());
		}

		// A failure surfaces as is
		try (
			final MockedConstruction<SFTPv3Client> mockedConstruction = Mockito.mockConstruction(
				SFTPv3Client.class,
				(mock, context) -> Mockito.when(mock.ls("/missing")).thenThrow(noSuchFile)
			)
		) {
			final SshClient sshClient = authenticatedClient();
			Assertions.assertThrows(SFTPException.class, () -> sshClient.listSubdirectories("/missing", null));
		}

		// Not authenticated
		try (final SshClient sshClient = new SshClient(HOSTNAME)) {
			Assertions.assertThrows(IllegalStateException.class, () -> sshClient.listSubdirectories("/opt", null));
		}
	}

	@Test
	void testAuthenticatePasswordRefusedIsSentOnce() throws Exception {
		try (
			final MockedConstruction<Connection> mockedConnection = Mockito.mockConstruction(
				Connection.class,
				(mock, context) -> {
					Mockito.when(mock.isAuthMethodAvailable(Mockito.eq(USERNAME), Mockito.anyString())).thenReturn(true);
					Mockito.when(mock.authenticateWithPassword(USERNAME, PASSWORD)).thenReturn(false);
				}
			);
			final SshClient sshClient = new SshClient(HOSTNAME)
		) {
			sshClient.connect(1000);

			Assertions.assertFalse(sshClient.authenticate(USERNAME, PASSWORD.toCharArray()));

			final Connection connection = mockedConnection.constructed().get(0);
			Mockito.verify(connection).authenticateWithPassword(USERNAME, PASSWORD);
			Mockito.verify(connection, Mockito.never()).authenticateWithKeyboardInteractive(Mockito.any(), Mockito.any());
		}
	}

	@Test
	void testAuthenticateKeyboardInteractiveAnswersThePasswordOnce() throws Exception {
		try (
			final MockedConstruction<Connection> mockedConnection = Mockito.mockConstruction(
				Connection.class,
				(mock, context) -> {
					Mockito.when(mock.isAuthMethodAvailable(USERNAME, "password")).thenReturn(false);
					Mockito.when(mock.isAuthMethodAvailable(USERNAME, "keyboard-interactive")).thenReturn(true);
					Mockito.when(mock.authenticateWithKeyboardInteractive(Mockito.eq(USERNAME), Mockito.any())).thenReturn(true);
				}
			);
			final SshClient sshClient = new SshClient(HOSTNAME)
		) {
			sshClient.connect(1000);

			Assertions.assertTrue(sshClient.authenticate(USERNAME, PASSWORD.toCharArray()));

			final Connection connection = mockedConnection.constructed().get(0);
			Mockito.verify(connection, Mockito.never()).authenticateWithPassword(Mockito.any(), Mockito.any());
			final ArgumentCaptor<InteractiveCallback> callbackCaptor = ArgumentCaptor.forClass(InteractiveCallback.class);
			Mockito.verify(connection).authenticateWithKeyboardInteractive(Mockito.eq(USERNAME), callbackCaptor.capture());
			final InteractiveCallback callback = callbackCaptor.getValue();

			Assertions.assertArrayEquals(new String[0], callback.replyToChallenge("", "", 0, new String[0], new boolean[0]));
			Assertions.assertArrayEquals(
				new String[] { USERNAME, PASSWORD },
				callback.replyToChallenge("", "", 2, new String[] { "Login: ", "Password: " }, new boolean[] { true, false })
			);
			Assertions.assertThrows(
				IllegalStateException.class,
				() -> callback.replyToChallenge("", "", 1, new String[] { "Password: " }, new boolean[] { false })
			);
		}
	}
}
